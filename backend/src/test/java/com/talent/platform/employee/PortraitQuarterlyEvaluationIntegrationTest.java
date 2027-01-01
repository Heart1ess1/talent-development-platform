package com.talent.platform.employee;

import com.talent.platform.security.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.math.BigDecimal;
import java.sql.Statement;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.*;

/**
 * 画像「综合评价」的季度视图：同一接口按 type=QUARTER 读季度汇总与季度等级。
 * <p>覆盖三件事：季度已发布能读到等级与各维分、季度未发布对本人不可见而管理端显示未发布、本人只能看自己且管理端按数据范围。
 * <p>需要一次性 MySQL 库：设置 PORTRAIT_TEST_DB_URL 后运行。
 */
@SpringBootTest
@EnabledIfEnvironmentVariable(named="PORTRAIT_TEST_DB_URL",matches=".+")
class PortraitQuarterlyEvaluationIntegrationTest {
  @DynamicPropertySource static void database(DynamicPropertyRegistry p){
    p.add("spring.datasource.url",()->System.getenv("PORTRAIT_TEST_DB_URL"));
    p.add("app.bootstrap.demo-users-enabled",()->false);
  }

  @Autowired JdbcTemplate db;
  @Autowired EmployeePortraitService portrait;
  @Autowired EmployeePortraitController controller;
  @Autowired PermissionService permissions;

  String tag;long admin,scheme;
  final String quarter="2027-Q3";

  BigDecimal d(String value){return new BigDecimal(value);}
  void login(long id){SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(permissions.load(id),null,List.of()));}
  long last(){return db.queryForObject("select last_insert_id()",Long.class);}
  long insert(String sql,Object...args){
    var key=new GeneratedKeyHolder();
    db.update(c->{var s=c.prepareStatement(sql,Statement.RETURN_GENERATED_KEYS);for(int i=0;i<args.length;i++)s.setObject(i+1,args[i]);return s;},key);
    return key.getKey().longValue();
  }

  @BeforeEach void fixture(){
    tag="pqe-"+UUID.randomUUID().toString().substring(0,8);
    db.update("insert into sys_user(username,display_name,password_hash,role,must_change_password) values(?,?,'unused','ADMIN',false)",tag+"-a",tag+"-a");admin=last();
    db.update("insert into sys_user_role(user_id,role_code,is_primary,assigned_by) values(?,'ADMIN',true,?)",admin,admin);
    db.update("insert into talent_batch(name) values(?)",tag);long batch=last();
    scheme=insert("insert into score_scheme(batch_id,period_type,dimension_version,version,status,effective_month,exam_enabled,exam_weight,task_enabled,task_weight,mentor_enabled,mentor_weight,station_enabled,station_weight,training_enabled,training_weight,created_by) values(?,'QUARTER',2,1,'PUBLISHED','2027-01-01',true,40,false,0,false,0,false,0,false,0,?)",batch,admin);
    login(admin);
  }

  @AfterEach void clear(){SecurityContextHolder.clearContext();}

  long employee(String suffix){
    db.update("insert into employee(employee_no,name,batch_id,status) values(?,?,?,'ACTIVE')",tag+suffix,tag+"-姓名"+suffix,db.queryForObject("select batch_id from score_scheme where id=?",Long.class,scheme));
    return last();
  }

  /** 季度汇总：已发布时带九维快照（考试 + 季度答辩），未发布就是草稿。 */
  long quarterSummary(long employee,String status){
    db.update("insert into score_summary(employee_id,summary_type,period_key,version,scheme_id,exam_score,defense_score,final_score,status,quarter_snapshot,published_at) values(?,'QUARTER',?,1,?,80,90,86,?,cast(? as json),?)",
      employee,quarter,scheme,status,"{\"components\":[{\"code\":\"EXAM\",\"sourceScore\":80,\"fullScore\":100,\"weight\":40,\"weightedScore\":32},{\"code\":\"DEFENSE\",\"sourceScore\":90,\"fullScore\":100,\"weight\":60,\"weightedScore\":54}]}","PUBLISHED".equals(status)?new java.sql.Timestamp(System.currentTimeMillis()):null);
    return last();
  }

  void grade(long employee,long summary,String grade){
    long batch=db.queryForObject("select batch_id from employee where id=?",Long.class,employee);
    var groups=db.queryForList("select id from quarterly_performance_group where talent_batch_id=? and quarter_key=? and version=1",batch,quarter);
    long group;
    if(groups.isEmpty()){
      db.update("insert into quarterly_performance_group(talent_batch_id,quarter_key,version,status,ratio_a,ratio_b,ratio_c,participant_count,distribution_snapshot,created_by,published_at) values(? ,?,1,'PUBLISHED',20,70,10,1,cast(? as json),?,now())",batch,quarter,"{\"targets\":[1,0,0],\"actual\":[1,0,0],\"tie_expanded\":false}",admin);
      group=last();
    }else group=((Number)groups.get(0).get("id")).longValue();
    var row=db.queryForMap("select employee_no,name from employee where id=?",employee);
    db.update("insert into quarterly_performance_member(group_id,employee_id,employee_no,employee_name,participating,summary_id,summary_version,final_score,rank_no,grade) values(?,?,?,?,true,?,1,86,1,?)",group,employee,row.get("employee_no"),row.get("name"),summary,grade);
  }

  @Test void publishedQuarterShowsGradeAndComponentScores(){
    long person=employee("01");long summary=quarterSummary(person,"PUBLISHED");grade(person,summary,"A");

    var page=portrait.evaluations(person,"QUARTER",1,20,null,null);

    assertThat(page.records()).hasSize(1);
    var row=page.records().get(0);
    assertThat(row.type()).isEqualTo("QUARTER");assertThat(row.period()).isEqualTo(quarter);
    assertThat(row.status()).isEqualTo("PUBLISHED");assertThat(row.performanceGrade()).isEqualTo("A");
    assertThat(row.examScore()).isEqualByComparingTo("80");assertThat(row.defenseScore()).isEqualByComparingTo("90");
    assertThat(row.finalScore()).isEqualByComparingTo("86");
    assertThat(row.quarterSnapshot()).contains("DEFENSE").contains("weight");
    // 月度视图不会混入季度记录。
    assertThat(portrait.evaluations(person,"MONTH",1,20,null,null).records()).isEmpty();
  }

  @Test void unpublishedQuarterIsHiddenFromEmployeeButVisibleAsDraftToManagers(){
    long person=employee("01");quarterSummary(person,"DRAFT");
    long employeeUser=insert("insert into sys_user(username,display_name,password_hash,role,must_change_password) values(?,?,'unused','EMPLOYEE',false)",tag+"-e",tag+"-e");
    db.update("insert into sys_user_role(user_id,role_code,is_primary,assigned_by) values(?,'EMPLOYEE',true,?)",employeeUser,employeeUser);
    db.update("update employee set user_id=? where id=?",employeeUser,person);

    login(employeeUser);
    assertThat(portrait.evaluations(person,"QUARTER",1,20,null,null).total()).isZero();

    login(admin);
    var page=portrait.evaluations(person,"QUARTER",1,20,null,null);
    assertThat(page.records()).hasSize(1);
    // 管理端能看到「未发布」，前端据此显示未发布而不是空白。
    assertThat(page.records().get(0).status()).isEqualTo("DRAFT");
    assertThat(page.records().get(0).performanceGrade()).isNull();
  }

  @Test void employeeOnlySeesOwnPortraitAndMentorStaysInScope(){
    long mine=employee("01"),other=employee("02");
    grade(mine,quarterSummary(mine,"PUBLISHED"),"A");
    grade(other,quarterSummary(other,"PUBLISHED"),"C");
    long employeeUser=insert("insert into sys_user(username,display_name,password_hash,role,must_change_password) values(?,?,'unused','EMPLOYEE',false)",tag+"-e",tag+"-e");
    db.update("insert into sys_user_role(user_id,role_code,is_primary,assigned_by) values(?,'EMPLOYEE',true,?)",employeeUser,employeeUser);
    db.update("update employee set user_id=? where id=?",employeeUser,mine);

    login(employeeUser);
    assertThat(controller.evaluations(mine,"QUARTER",1,20,null,null).data().records()).hasSize(1);
    // 本人不能看别人：与画像其他页一致，走 requireEmployee 拦截。
    assertThatThrownBy(()->controller.evaluations(other,"QUARTER",1,20,null,null)).isInstanceOf(org.springframework.security.access.AccessDeniedException.class);

    long mentorUser=insert("insert into sys_user(username,display_name,password_hash,role,must_change_password) values(?,?,'unused','MENTOR',false)",tag+"-m",tag+"-m");
    db.update("insert into sys_user_role(user_id,role_code,is_primary,assigned_by) values(?,'MENTOR',true,?)",mentorUser,mentorUser);
    db.update("update employee set mentor_user_id=? where id=?",mentorUser,mine);
    login(mentorUser);
    assertThat(controller.evaluations(mine,"QUARTER",1,20,null,null).data().records()).hasSize(1);
    assertThatThrownBy(()->controller.evaluations(other,"QUARTER",1,20,null,null)).isInstanceOf(org.springframework.security.access.AccessDeniedException.class);

    login(admin);
    assertThat(controller.evaluations(other,"QUARTER",1,20,null,null).data().records()).hasSize(1);
  }
}
