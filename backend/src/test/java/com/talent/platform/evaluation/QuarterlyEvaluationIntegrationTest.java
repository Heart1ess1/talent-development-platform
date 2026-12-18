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
import java.util.UUID;

import static org.assertj.core.api.Assertions.*;

/** 需要独立 MySQL 库：设置 QUARTER_TEST_DB_URL 后运行。 */
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.MOCK)
@EnabledIfEnvironmentVariable(named="QUARTER_TEST_DB_URL",matches=".+")
class QuarterlyEvaluationIntegrationTest {
  @DynamicPropertySource static void database(DynamicPropertyRegistry p){
    p.add("spring.datasource.url",()->System.getenv("QUARTER_TEST_DB_URL"));
    p.add("app.bootstrap.demo-users-enabled",()->false);
  }
  @Autowired JdbcTemplate db;
  @Autowired EvaluationService evaluation;
  @Autowired EvaluationController evaluations;
  @Autowired AdjustmentController adjustments;
  @Autowired PermissionService permissions;
  long admin,mentor,batch,employee,quarterScheme,monthScheme;
  String tag,key="2027-Q1";

  void login(long id){RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(new MockHttpServletRequest()));SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(permissions.load(id),null,List.of()));}
  long last(){return db.queryForObject("select last_insert_id()",Long.class);}

  @BeforeEach void fixture(){
    tag="qt-"+UUID.randomUUID().toString().substring(0,8);
    db.update("insert into sys_user(username,display_name,password_hash,role,must_change_password) values(?,?,'unused','ADMIN',false)",tag,tag);admin=last();
    db.update("insert into sys_user_role(user_id,role_code,is_primary,assigned_by) values(?,'ADMIN',true,?)",admin,admin);
    db.update("insert into sys_user(username,display_name,password_hash,role,must_change_password) values(?,?,'unused','MENTOR',false)",tag+"m",tag+"m");mentor=last();
    db.update("insert into sys_user_role(user_id,role_code,is_primary,assigned_by) values(?,'MENTOR',true,?)",mentor,mentor);
    login(admin);
    db.update("insert into talent_batch(name) values(?)",tag);batch=last();
    db.update("insert into employee(employee_no,name,batch_id,status,mentor_user_id) values(?,?,?,'ACTIVE',?)",tag+"-01",tag+"-01",batch,mentor);employee=last();
    // 八维口径：旧六维 MENTOR 维度改为技管老师评价（取 employee.mentor_user_id），季度权重 60% + 季度答辩 40%。
    db.update("insert into score_scheme(batch_id,period_type,dimension_version,version,status,effective_month,effective_quarter,exam_enabled,exam_weight,task_enabled,task_weight,mentor_enabled,mentor_weight,mentor_max_score,station_enabled,station_weight,training_enabled,training_weight,tech_manager_enabled,tech_manager_weight,tech_manager_max_score,defense_enabled,defense_weight,defense_max_score,defense_scope,quarter_bonus_cap,quarter_deduction_cap,bonus_cap,deduction_cap,created_by) values(?,'QUARTER',2,1,'PUBLISHED',?,'2027-Q1',false,0,false,0,false,0,100,false,0,false,0,true,60,100,true,40,100,'QUARTER',5,5,10,10,?)",batch,YearMonth.of(2027,1).atDay(1),admin);quarterScheme=last();
    db.update("insert into score_scheme(batch_id,period_type,dimension_version,version,status,effective_month,exam_enabled,exam_weight,task_enabled,task_weight,mentor_enabled,mentor_weight,mentor_max_score,station_enabled,station_weight,training_enabled,training_weight,tech_manager_enabled,tech_manager_weight,tech_manager_max_score,defense_enabled,defense_weight,defense_scope,created_by) values(?,'MONTH',2,2,'PUBLISHED',?,false,0,false,0,false,0,100,false,0,false,0,true,100,100,false,0,'MONTH',?)",batch,YearMonth.of(2027,1).atDay(1),admin);monthScheme=last();
  }
  @AfterEach void clear(){SecurityContextHolder.clearContext();RequestContextHolder.resetRequestAttributes();}

  private void mentorScore(){db.update("insert into quarter_evaluation(employee_id,period_key,evaluator_type,evaluator_user_id,scope_id,score,comment) values(?,?,'TECH_MANAGER',?,0,80,'季度表现稳定')",employee,key,mentor);}
  private void monthlyMentorScore(){db.update("insert into monthly_evaluation(employee_id,period_month,evaluator_type,evaluator_user_id,score,comment) values(?,?,'TECH_MANAGER',?,80,'月度表现')",employee,YearMonth.of(2027,3).atDay(1),mentor);}
  private void defense(String score){db.update("insert into defense_session(talent_batch_id,stage_no,period_key,version,created_by) values(?,1,?,1,?)",batch,key,admin);long session=last();db.update("insert into defense_result(employee_id,employee_no,employee_name,period_month,score,full_score,status,session_id,version,created_by) values(?,?,?,?,?,100,'PUBLISHED',?,1,?)",employee,tag+"-01",tag+"-01",YearMonth.of(2027,3).atDay(1),new BigDecimal(score),session,admin);}
  private void adjustment(String type,String points,String periodType,String periodKey){db.update("insert into score_adjustment(employee_id,period_month,period_type,period_key,adjustment_type,points,reason,created_by) values(?,?,?,?,?,?,?,?)",employee,YearMonth.of(2027,3).atDay(1),periodType,periodKey,type,new BigDecimal(points),"季度表现",admin);}

  @Test void quarterScoreCombinesComponentsDefenseAndAdjustments(){
    mentorScore();defense("90");adjustment("BONUS","3","QUARTER",key);adjustment("DEDUCTION","1","QUARTER",key);
    var value=evaluation.calculateQuarter(employee,key,evaluation.schemeById(quarterScheme),null);
    assertThat(value.missing()).isEmpty();
    assertThat(value.bonus()).isEqualByComparingTo("3");
    assertThat(value.deduction()).isEqualByComparingTo("1");
    assertThat(value.finalScore()).isEqualByComparingTo("86.00");
    assertThat(value.snapshot()).contains("quarter","adjustments","components");
  }

  @Test void quarterBonusIsCappedByQuarterTemplate(){
    mentorScore();defense("90");adjustment("BONUS","8","QUARTER",key);
    var value=evaluation.calculateQuarter(employee,key,evaluation.schemeById(quarterScheme),null);
    assertThat(value.bonus()).isEqualByComparingTo("5");
    assertThat(value.finalScore()).isEqualByComparingTo("89.00");
  }

  @Test void missingQuarterDefenseBlocksFinalScore(){
    mentorScore();
    var value=evaluation.calculateQuarter(employee,key,evaluation.schemeById(quarterScheme),null);
    assertThat(value.missing()).containsExactly("DEFENSE");
    assertThat(value.finalScore()).isNull();
  }

  @Test void monthlyScoreIgnoresQuarterAdjustmentsInTheSameMonth(){
    monthlyMentorScore();
    assertThat((BigDecimal)evaluation.monthlyDetail(employee,YearMonth.of(2027,3)).get("finalScore")).isEqualByComparingTo("80");
    adjustment("BONUS","5","QUARTER",key);
    assertThat((BigDecimal)evaluation.monthlyDetail(employee,YearMonth.of(2027,3)).get("finalScore")).isEqualByComparingTo("80");
    assertThat(evaluation.sumQuarterAdjustment(employee,key,"BONUS")).isEqualByComparingTo("5");
  }

  @Test void quarterDraftCanBePublishedAndReopened(){
    mentorScore();defense("90");
    long summary=evaluation.writeQuarter(employee,key,evaluation.schemeById(quarterScheme),null);
    evaluations.publish(summary,new EvaluationController.PublishRequest(null,null));
    assertThat(db.queryForObject("select status from score_summary where id=?",String.class,summary)).isEqualTo("PUBLISHED");
    assertThat(evaluation.isQuarterLocked(employee,key)).isTrue();
    long reopened=evaluation.writeQuarter(employee,key,evaluation.schemeById(quarterScheme),null);
    assertThat(reopened).isNotEqualTo(summary);
    assertThat(db.queryForObject("select version from score_summary where id=?",Integer.class,reopened)).isEqualTo(2);
    assertThat(evaluation.isQuarterLocked(employee,key)).isFalse();
  }

  @Test void employeeCannotReadEvaluationConfigurationButKeepsOwnViews(){
    db.update("insert into sys_user(username,display_name,password_hash,role,must_change_password) values(?,?,'unused','EMPLOYEE',false)",tag+"e",tag+"e");
    long employeeUser=last();
    db.update("insert into sys_user_role(user_id,role_code,is_primary,assigned_by) values(?,'EMPLOYEE',true,?)",employeeUser,employeeUser);
    db.update("update employee set user_id=? where id=?",employeeUser,employee);
    login(employeeUser);
    assertThatThrownBy(()->evaluations.templates()).isInstanceOf(org.springframework.security.access.AccessDeniedException.class);
    assertThatThrownBy(()->evaluations.template(quarterScheme)).isInstanceOf(org.springframework.security.access.AccessDeniedException.class);
    assertThatThrownBy(()->evaluations.schemes(null)).isInstanceOf(org.springframework.security.access.AccessDeniedException.class);
    assertThatThrownBy(()->evaluations.scheme(quarterScheme)).isInstanceOf(org.springframework.security.access.AccessDeniedException.class);
    assertThatThrownBy(()->evaluations.monthlyDetail(employee,YearMonth.of(2027,3))).isInstanceOf(org.springframework.security.access.AccessDeniedException.class);
    assertThat(evaluations.summaries(employee).data()).isEmpty();
    assertThat(adjustments.myTasks(null).data()).isEmpty();
    login(mentor);
    assertThat(evaluations.templates().data()).isNotNull();
    assertThat(evaluations.schemes(null).data()).isNotEmpty();
    login(admin);
    assertThat(evaluations.scheme(quarterScheme).data()).containsEntry("id",quarterScheme);
  }

  @Test void rosterListsEveryEmployeeAndLatestQuarterResult(){
    db.update("insert into employee(employee_no,name,batch_id,status,mentor_user_id) values(?,?,?,'ACTIVE',?)",tag+"-02",tag+"-02",batch,mentor);long second=last();
    var empty=evaluations.summaryRoster("QUARTER",null,key,batch,null,null,tag).data();
    assertThat(empty).extracting(row->row.get("employeeId")).containsExactly(employee,second);
    assertThat(empty).allMatch(row->"NOT_STARTED".equals(row.get("status")));
    mentorScore();defense("90");
    long summary=evaluation.writeQuarter(employee,key,evaluation.schemeById(quarterScheme),null);
    var rows=evaluations.summaryRoster("QUARTER",null,key,batch,null,null,tag).data();
    assertThat(rows).hasSize(2);
    var row=rows.stream().filter(item->((Number)item.get("employeeId")).longValue()==employee).findFirst().orElseThrow();
    assertThat(row).containsEntry("status","DRAFT").containsEntry("summaryId",summary);
    assertThat((BigDecimal)row.get("finalScore")).isEqualByComparingTo("84.00");
    assertThat((List<?>)row.get("components")).isNotEmpty();
    assertThat(rows.stream().filter(item->((Number)item.get("employeeId")).longValue()==second).findFirst().orElseThrow()).containsEntry("status","NOT_STARTED");
  }

  @Test void quarterlySchemeIsMatchedIndependentlyFromMonthlySchemes(){
    assertThat(evaluation.quarterSchemeFor(employee,key)).containsEntry("id",quarterScheme);
    assertThat(evaluation.schemeFor(employee,YearMonth.of(2027,3))).containsEntry("id",monthScheme);
    assertThat(evaluation.schemeFor(employee,YearMonth.of(2027,1))).containsEntry("id",monthScheme);
  }

  @Test void publishedSchemeDetailIsReadableByViewRole(){
    db.update("insert into score_scheme(batch_id,period_type,dimension_version,version,status,effective_month,exam_enabled,exam_weight,task_enabled,task_weight,mentor_enabled,mentor_weight,mentor_max_score,station_enabled,station_weight,training_enabled,training_weight,tech_manager_enabled,tech_manager_weight,tech_manager_max_score,defense_enabled,defense_weight,defense_scope,created_by) values(?,'MONTH',2,9,'DRAFT',?,false,0,false,0,false,0,100,false,0,false,0,true,100,100,false,0,'MONTH',?)",batch,YearMonth.of(2027,2).atDay(1),admin);
    long draft=last();
    evaluations.publishScheme(draft);
    login(mentor);
    var detail=evaluations.scheme(draft).data();
    assertThat(detail).containsEntry("status","PUBLISHED").containsEntry("publisher_name",tag).containsKeys("examSourceWeights","taskSourceWeights","published_at","version");
    assertThat(detail.get("published_at")).isNotNull();
  }
}
