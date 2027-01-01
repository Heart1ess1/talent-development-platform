package com.talent.platform.evaluation;

import com.talent.platform.security.PermissionService;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.math.BigDecimal;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.*;

/** 需要独立 MySQL 库：设置 QUARTER_PERFORMANCE_TEST_DB_URL 后运行。 */
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.MOCK)
@EnabledIfEnvironmentVariable(named="QUARTER_PERFORMANCE_TEST_DB_URL",matches=".+")
class QuarterlyPerformanceIntegrationTest {
  @DynamicPropertySource static void database(DynamicPropertyRegistry p){
    p.add("spring.datasource.url",()->System.getenv("QUARTER_PERFORMANCE_TEST_DB_URL"));
    p.add("app.bootstrap.demo-users-enabled",()->false);
  }
  @Autowired JdbcTemplate db;
  @Autowired EvaluationController evaluations;
  @Autowired QuarterlyPerformanceService performance;
  @Autowired MonthlyPerformanceService monthlyPerformance;
  @Autowired PermissionService permissions;
  long admin,batch,emp1,emp2,mentor;
  String tag,key="2027-Q1";

  void login(long id){RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(new MockHttpServletRequest()));SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(permissions.load(id),null,List.of()));}
  long last(){return db.queryForObject("select last_insert_id()",Long.class);}

  @BeforeEach void fixture(){
    tag="qp-"+UUID.randomUUID().toString().substring(0,8);
    db.update("insert into sys_user(username,display_name,password_hash,role,must_change_password) values(?,?,'unused','ADMIN',false)",tag,tag);admin=last();
    db.update("insert into sys_user_role(user_id,role_code,is_primary,assigned_by) values(?,'ADMIN',true,?)",admin,admin);
    db.update("insert into sys_user(username,display_name,password_hash,role,must_change_password) values(?,?,'unused','MENTOR',false)",tag+"m",tag+"m");mentor=last();
    db.update("insert into sys_user_role(user_id,role_code,is_primary,assigned_by) values(?,'MENTOR',true,?)",mentor,mentor);
    login(admin);
    db.update("insert into talent_batch(name) values(?)",tag);batch=last();
    db.update("insert into employee(employee_no,name,batch_id,status,mentor_user_id) values(?,?,?,'ACTIVE',?)",tag+"-01",tag+"-01",batch,mentor);emp1=last();
    db.update("insert into employee(employee_no,name,batch_id,status,mentor_user_id) values(?,?,?,'ACTIVE',?)",tag+"-02",tag+"-02",batch,mentor);emp2=last();
    // 八维口径：旧六维 MENTOR 维度改为技管老师评价（取 employee.mentor_user_id），季度权重 100%。
    db.update("insert into score_scheme(batch_id,period_type,dimension_version,version,status,effective_month,effective_quarter,exam_enabled,exam_weight,task_enabled,task_weight,mentor_enabled,mentor_weight,mentor_max_score,station_enabled,station_weight,training_enabled,training_weight,tech_manager_enabled,tech_manager_weight,tech_manager_max_score,defense_enabled,defense_weight,defense_max_score,defense_scope,quarter_bonus_cap,quarter_deduction_cap,bonus_cap,deduction_cap,created_by) values(?,'QUARTER',2,1,'PUBLISHED',?,'2027-Q1',false,0,false,0,false,0,100,false,0,false,0,true,100,100,false,0,100,'QUARTER',5,5,10,10,?)",batch,YearMonth.of(2027,1).atDay(1),admin);
    score(emp1,"80");score(emp2,"80");
  }
  @AfterEach void clear(){SecurityContextHolder.clearContext();RequestContextHolder.resetRequestAttributes();}

  private void score(long employee,String value){db.update("insert into quarter_evaluation(employee_id,period_key,evaluator_type,evaluator_user_id,scope_id,score,comment) values(?,?,'TECH_MANAGER',?,0,?,'季度表现')",employee,key,mentor,new BigDecimal(value));}
  private Map<String,Object> group(long id){return performance.detail(id);}
  @SuppressWarnings("unchecked") private List<Map<String,Object>> members(long id){return (List<Map<String,Object>>)group(id).get("members");}
  private long summary(long employee){return db.queryForObject("select id from score_summary where employee_id=? and summary_type='QUARTER' and period_key=? order by version desc limit 1",Long.class,employee,key);}

  @Test void allocationUsesSameRatioAndTieRuleThenLocksAfterPublish(){
    long id=performance.save(batch,key,new BigDecimal("50"),new BigDecimal("50"),BigDecimal.ZERO);
    var preview=performance.preview(id);
    assertThat(preview.get("canPublish")).isEqualTo(true);
    var g=((List<Map<String,Object>>)preview.get("groups")).get(0);
    assertThat(g.get("tie_expanded")).isEqualTo(true);
    assertThat((List<Integer>)g.get("actual")).containsExactly(2,0,0);
    for(var member:(List<Map<String,Object>>)g.get("members"))assertThat(member.get("grade")).isEqualTo("A");
    performance.publish(id,(String)preview.get("reviewToken"));
    assertThat(db.queryForObject("select status from quarterly_performance_group where id=?",String.class,id)).isEqualTo("PUBLISHED");
    assertThat(db.queryForObject("select count(*) from score_summary s join employee e on e.id=s.employee_id where e.batch_id=? and s.summary_type='QUARTER' and s.period_key=? and s.status='PUBLISHED'",Integer.class,batch,key)).isEqualTo(2);
    assertThatThrownBy(()->performance.save(batch,key,new BigDecimal("20"),new BigDecimal("70"),new BigDecimal("10"))).isInstanceOf(com.talent.platform.common.BusinessException.class);
    assertThatThrownBy(()->performance.participation(id,emp1,false,"测试")).isInstanceOf(com.talent.platform.common.BusinessException.class);
  }

  @Test void reopenUnlocksRecomputesWithoutDuplicatesAndKeepsMonthlyIndependent(){
    long monthly=monthlyPerformance.save(batch,YearMonth.of(2027,3),new BigDecimal("20"),new BigDecimal("70"),new BigDecimal("10"));
    long id=performance.save(batch,key,new BigDecimal("20"),new BigDecimal("70"),new BigDecimal("10"));
    var preview=performance.preview(id);
    performance.publish(id,(String)preview.get("reviewToken"));
    assertThat(db.queryForObject("select grade from quarterly_performance_member where group_id=? and employee_id=?",String.class,id,emp1)).isNotNull();
    performance.reopen(id,"季度成绩需修订");
    assertThat(db.queryForObject("select status from quarterly_performance_group where id=?",String.class,id)).isEqualTo("DRAFT");
    assertThat(db.queryForObject("select count(*) from quarterly_performance_member where group_id=? and grade is not null",Integer.class,id)).isZero();
    var recalculated=performance.preview(id);
    performance.publish(id,(String)recalculated.get("reviewToken"));
    assertThat(db.queryForObject("select count(*) from quarterly_performance_group where talent_batch_id=? and quarter_key=?",Integer.class,batch,key)).isEqualTo(1);
    assertThat(db.queryForObject("select count(*) from quarterly_performance_member where group_id=?",Integer.class,id)).isEqualTo(2);
    assertThat(db.queryForObject("select status from monthly_performance_group where id=?",String.class,monthly)).isEqualTo("DRAFT");
    assertThat(db.queryForObject("select count(*) from monthly_performance_member where group_id=? and grade is not null",Integer.class,monthly)).isZero();
  }

  @Test void publishingQuarterSummariesGeneratesGradesAndReopenSummaryUnlocks(){
    long id=performance.save(batch,key,new BigDecimal("20"),new BigDecimal("70"),new BigDecimal("10"));
    performance.preview(id);
    evaluations.publishBatch("QUARTER",null,key,batch,null,null,null,null,null);
    assertThat(db.queryForObject("select status from quarterly_performance_group where id=?",String.class,id)).isEqualTo("PUBLISHED");
    assertThat(db.queryForObject("select count(*) from quarterly_performance_member where group_id=? and grade is not null",Integer.class,id)).isEqualTo(2);
    // 员工端「我的评价」也能读到季度等级（此前季度行没有等级字段）。
    assertThat(evaluations.summaries(emp1).data()).filteredOn(row->"QUARTER".equals(row.get("summary_type"))).extracting(row->row.get("performance_grade")).doesNotContainNull();
    evaluations.reopen(summary(emp1),new EvaluationController.ReopenRequest("季度成绩修订"));
    assertThat(db.queryForObject("select status from quarterly_performance_group where id=?",String.class,id)).isEqualTo("DRAFT");
  }
}
