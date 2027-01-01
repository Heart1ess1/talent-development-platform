package com.talent.platform.evaluation;

import com.talent.platform.common.BusinessException;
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
import java.util.UUID;

import static org.assertj.core.api.Assertions.*;

/** 需要独立 MySQL 库：设置 ADJUSTMENT_TEST_DB_URL 后运行。 */
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.MOCK)
@EnabledIfEnvironmentVariable(named="ADJUSTMENT_TEST_DB_URL",matches=".+")
class AdjustmentWorkflowIntegrationTest {
  @DynamicPropertySource static void database(DynamicPropertyRegistry p){
    p.add("spring.datasource.url",()->System.getenv("ADJUSTMENT_TEST_DB_URL"));
    p.add("app.bootstrap.demo-users-enabled",()->false);
  }
  @Autowired JdbcTemplate db;
  @Autowired AdjustmentService service;
  @Autowired PermissionService permissions;
  long admin,batch,employee,bonusCategory,deductionCategory;
  String tag,period="2027-05";

  void login(long id){RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(new MockHttpServletRequest()));SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(permissions.load(id),null,List.of()));}
  long last(){return db.queryForObject("select last_insert_id()",Long.class);}

  @BeforeEach void fixture(){
    tag="at-"+UUID.randomUUID().toString().substring(0,8);
    db.update("insert into sys_user(username,display_name,password_hash,role,must_change_password) values(?,?,'unused','ADMIN',false)",tag,tag);admin=last();
    db.update("insert into sys_user_role(user_id,role_code,is_primary,assigned_by) values(?,'ADMIN',true,?)",admin,admin);
    login(admin);
    db.update("insert into talent_batch(name) values(?)",tag);batch=last();
    db.update("insert into employee(employee_no,name,batch_id,status) values(?,?,?,'ACTIVE')",tag+"-01",tag+"-01",batch);employee=last();
    db.update("insert into evaluation_adjustment_category(adjust_type,name,suggested_points,max_points,created_by,updated_by) values('BONUS',?,3,5,?,?)",tag+"-突出贡献",admin,admin);bonusCategory=last();
    db.update("insert into evaluation_adjustment_category(adjust_type,name,suggested_points,max_points,created_by,updated_by) values('DEDUCTION',?,2,5,?,?)",tag+"-违规扣分",admin,admin);deductionCategory=last();
  }
  @AfterEach void clear(){SecurityContextHolder.clearContext();RequestContextHolder.resetRequestAttributes();}

  private long scheme(){
    db.update("insert into score_scheme(batch_id,period_type,dimension_version,version,status,effective_month,exam_enabled,exam_weight,task_enabled,task_weight,mentor_enabled,mentor_weight,mentor_max_score,station_enabled,station_weight,training_enabled,training_weight,tech_manager_enabled,tech_manager_weight,tech_manager_max_score,defense_enabled,defense_weight,defense_scope,created_by) values(?,'MONTH',2,1,'PUBLISHED',?,false,0,false,0,false,0,100,false,0,false,0,true,100,100,false,0,'MONTH',?)",batch,YearMonth.parse(period).atDay(1),admin);
    return last();
  }
  private long task(String type,long category){
    return service.create("季度突出贡献加分",type,"MONTH",period,batch,null,3,"说明",List.of(category),AdjustmentService.Scope.manual(List.of(employee)),admin);
  }

  @Test void publishRequiresPublishedSchemeAndParticipants(){
    assertThatThrownBy(()->service.create("空参与人","BONUS","MONTH",period,batch,null,3,"说明",List.of(bonusCategory),AdjustmentService.Scope.manual(List.of()),admin)).isInstanceOf(BusinessException.class);
    long task=task("BONUS",bonusCategory);
    assertThatThrownBy(()->service.publish(task,0)).isInstanceOf(BusinessException.class).hasMessageContaining("评分方案");
    scheme();service.publish(task,0);
    assertThat(service.task(task,false)).containsEntry("status","PUBLISHED");
  }

  @Test void approvedClaimWritesOneAdjustmentAndCannotBeReviewedTwice(){
    scheme();long task=task("BONUS",bonusCategory);service.publish(task,0);
    long claim=service.submit(task,employee,new AdjustmentService.ClaimSubmission(employee,bonusCategory,"主导产线改造",null),"EMPLOYEE",admin);
    service.review(claim,"APPROVE",new BigDecimal("4"),"表现突出",admin);
    var row=db.queryForMap("select * from score_adjustment where claim_id=?",claim);
    assertThat(row.get("period_type")).isEqualTo("MONTH");
    assertThat(row.get("period_key")).isEqualTo(period);
    assertThat(row.get("source")).isEqualTo("EMPLOYEE");
    assertThat(new BigDecimal(String.valueOf(row.get("points")))).isEqualByComparingTo("4");
    assertThatThrownBy(()->service.review(claim,"APPROVE",new BigDecimal("5"),"重复评定",admin)).isInstanceOf(BusinessException.class);
    assertThat(db.queryForObject("select count(*) from score_adjustment where claim_id=?",Integer.class,claim)).isEqualTo(1);
  }

  @Test void awardedPointsCannotExceedCategoryLimit(){
    scheme();long task=task("BONUS",bonusCategory);service.publish(task,0);
    long claim=service.submit(task,employee,new AdjustmentService.ClaimSubmission(employee,bonusCategory,"内容",null),"EMPLOYEE",admin);
    assertThatThrownBy(()->service.review(claim,"APPROVE",new BigDecimal("9"),null,admin)).isInstanceOf(BusinessException.class).hasMessageContaining("上限");
  }

  @Test void deductionEntryIsEffectiveImmediatelyAndCanBeRevoked(){
    scheme();long task=task("DEDUCTION",deductionCategory);service.publish(task,0);
    long claim=service.adminEntry(task,List.of(employee),deductionCategory,"培训无故缺席",new BigDecimal("2"),admin);
    assertThat(db.queryForObject("select source from score_adjustment where claim_id=?",String.class,claim)).isEqualTo("ADMIN");
    assertThat(db.queryForObject("select status from adjustment_claim where id=?",String.class,claim)).isEqualTo("APPROVED");
    service.revoke(claim,"误登记",admin);
    assertThat(db.queryForObject("select count(*) from score_adjustment where claim_id=?",Integer.class,claim)).isZero();
    assertThat(db.queryForObject("select status from adjustment_claim where id=?",String.class,claim)).isEqualTo("REVOKED");
  }

  @Test void closedTaskKeepsClaimsReviewableButBlocksNewSubmissions(){
    scheme();long task=task("BONUS",bonusCategory);service.publish(task,0);
    long claim=service.submit(task,employee,new AdjustmentService.ClaimSubmission(employee,bonusCategory,"内容",null),"EMPLOYEE",admin);
    service.close(task,1);
    service.review(claim,"APPROVE",new BigDecimal("3"),null,admin);
    assertThat(db.queryForObject("select status from adjustment_claim where id=?",String.class,claim)).isEqualTo("APPROVED");
    assertThatThrownBy(()->service.submit(task,employee,new AdjustmentService.ClaimSubmission(employee,bonusCategory,"再次提交",null),"EMPLOYEE",admin)).isInstanceOf(BusinessException.class);
  }

  /**
   * 反证用例：任务列表同时给出「项数」与「人数」两套口径。
   * 一人两条申报只评一条时：申报项数=2、已评项数=1，但申报人数=1、待评人数仍=1；
   * 两条都评完后待评人数才归零，避免界面把「项」当成「人」。
   */
  @Test void taskListSeparatesItemCountsFromEmployeeCounts(){
    db.update("insert into evaluation_adjustment_category(adjust_type,name,suggested_points,max_points,created_by,updated_by) values('BONUS',?,2,5,?,?)",tag+"-协同贡献",admin,admin);
    long second=db.queryForObject("select id from evaluation_adjustment_category where name=?",Long.class,tag+"-协同贡献");
    scheme();
    long task=service.create("季度突出贡献加分","BONUS","MONTH",period,batch,null,3,"说明",List.of(bonusCategory,second),AdjustmentService.Scope.manual(List.of(employee)),admin);
    service.publish(task,0);
    long first=service.submit(task,employee,new AdjustmentService.ClaimSubmission(employee,bonusCategory,"主导产线改造",null),"EMPLOYEE",admin);
    long other=service.submit(task,employee,new AdjustmentService.ClaimSubmission(employee,second,"跨班组协同",null),"EMPLOYEE",admin);

    var row=service.tasks(null,null,null,null).stream().filter(x->task==((Number)x.get("id")).longValue()).findFirst().orElseThrow();
    assertThat(((Number)row.get("claim_count")).intValue()).isEqualTo(2);
    assertThat(((Number)row.get("pending_count")).intValue()).isEqualTo(2);
    assertThat(((Number)row.get("claim_employee_count")).intValue()).isEqualTo(1);
    assertThat(((Number)row.get("pending_employee_count")).intValue()).isEqualTo(1);

    service.review(first,"APPROVE",new BigDecimal("3"),"表现突出",admin);

    row=service.tasks(null,null,null,null).stream().filter(x->task==((Number)x.get("id")).longValue()).findFirst().orElseThrow();
    assertThat(((Number)row.get("claim_count")).intValue()).isEqualTo(2);
    assertThat(((Number)row.get("pending_count")).intValue()).isEqualTo(1);
    assertThat(((Number)row.get("claim_employee_count")).intValue()).isEqualTo(1);
    assertThat(((Number)row.get("pending_employee_count")).intValue()).isEqualTo(1);

    service.review(other,"APPROVE",new BigDecimal("2"),"协同有效",admin);

    row=service.tasks(null,null,null,null).stream().filter(x->task==((Number)x.get("id")).longValue()).findFirst().orElseThrow();
    assertThat(((Number)row.get("pending_count")).intValue()).isZero();
    assertThat(((Number)row.get("pending_employee_count")).intValue()).isZero();
  }

  @Test void legacySixDimensionSchemeCannotPublishAdjustmentTask(){
    db.update("insert into score_scheme(batch_id,period_type,dimension_version,version,status,effective_month,exam_enabled,exam_weight,task_enabled,task_weight,mentor_enabled,mentor_weight,mentor_max_score,station_enabled,station_weight,training_enabled,training_weight,defense_enabled,defense_weight,defense_scope,created_by) values(?,'MONTH',1,1,'PUBLISHED',?,false,0,false,0,true,100,100,false,0,false,0,false,0,'MONTH',?)",batch,YearMonth.parse(period).atDay(1),admin);
    long task=task("BONUS",bonusCategory);
    assertThatThrownBy(()->service.publish(task,0)).isInstanceOf(BusinessException.class).hasMessageContaining("八维");
  }
}
