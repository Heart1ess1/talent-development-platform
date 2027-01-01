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

/** 需要独立 MySQL 库：设置 AUTOMATION_TEST_DB_URL 后运行。 */
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.MOCK)
@EnabledIfEnvironmentVariable(named="AUTOMATION_TEST_DB_URL",matches=".+")
class EvaluationAutomationIntegrationTest {
  @DynamicPropertySource static void database(DynamicPropertyRegistry p){
    p.add("spring.datasource.url",()->System.getenv("AUTOMATION_TEST_DB_URL"));
    p.add("app.bootstrap.demo-users-enabled",()->false);
  }
  @Autowired JdbcTemplate db;
  @Autowired EvaluationService evaluation;
  @Autowired EvaluationController evaluations;
  @Autowired EvaluationAssignmentService assignments;
  @Autowired PermissionService permissions;
  long admin,mentor,batch,employee,template,monthScheme,quarterScheme;
  String tag;
  final YearMonth month=YearMonth.of(2027,2);
  final String quarter="2027-Q1";

  void login(long id){RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(new MockHttpServletRequest()));SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(permissions.load(id),null,List.of()));}
  long last(){return db.queryForObject("select last_insert_id()",Long.class);}
  int drafts(String type,String key){return db.queryForObject("select count(*) from score_summary where employee_id=? and summary_type=? and period_key=?",Integer.class,employee,type,key);}
  int tasks(){return db.queryForObject("select count(*) from evaluation_rating_task where employee_id=? and period_month=?",Integer.class,employee,month.atDay(1));}

  @BeforeEach void fixture(){
    tag="au-"+UUID.randomUUID().toString().substring(0,8);
    db.update("insert into sys_user(username,display_name,password_hash,role,must_change_password) values(?,?,'unused','ADMIN',false)",tag,tag);admin=last();
    db.update("insert into sys_user_role(user_id,role_code,is_primary,assigned_by) values(?,'ADMIN',true,?)",admin,admin);
    db.update("insert into sys_user(username,display_name,password_hash,role,must_change_password) values(?,?,'unused','MENTOR',false)",tag+"m",tag+"m");mentor=last();
    db.update("insert into sys_user_role(user_id,role_code,is_primary,assigned_by) values(?,'MENTOR',true,?)",mentor,mentor);
    login(admin);
    db.update("insert into talent_batch(name) values(?)",tag);batch=last();
    db.update("insert into employee(employee_no,name,batch_id,status,mentor_user_id) values(?,?,?,'ACTIVE',?)",tag+"-01",tag+"-01",batch,mentor);employee=last();
    // 八维口径：旧六维 MENTOR 维度改为技管老师评价（评分人取 employee.mentor_user_id），权重 100%。
    db.update("insert into evaluation_template(name,description,period_type,dimension_version,status,exam_enabled,exam_weight,exam_max_score,task_enabled,task_weight,task_max_score,mentor_enabled,mentor_weight,mentor_max_score,station_enabled,station_weight,station_max_score,station_aggregation_mode,training_enabled,training_weight,training_max_score,tech_manager_enabled,tech_manager_weight,tech_manager_max_score,defense_enabled,defense_weight,defense_max_score,defense_scope,bonus_cap,deduction_cap,quarter_bonus_cap,quarter_deduction_cap,quarter_month1_weight,quarter_month2_weight,quarter_month3_weight,created_by,updated_by) values(?,?,'MONTH',2,'ACTIVE',false,0,100,false,0,100,false,0,100,false,0,100,'AUTO_BY_DAYS',false,0,100,true,100,100,false,0,100,'MONTH',10,10,10,10,33.33,33.33,33.34,?,?)",tag+"模板",tag,admin,admin);template=last();
    db.update("insert into score_scheme(batch_id,period_type,dimension_version,version,status,effective_month,exam_enabled,exam_weight,task_enabled,task_weight,mentor_enabled,mentor_weight,mentor_max_score,station_enabled,station_weight,training_enabled,training_weight,tech_manager_enabled,tech_manager_weight,tech_manager_max_score,defense_enabled,defense_weight,defense_scope,created_by) values(?,'MONTH',2,1,'PUBLISHED',?,false,0,false,0,false,0,100,false,0,false,0,true,100,100,false,0,'MONTH',?)",batch,month.atDay(1),admin);monthScheme=last();
    db.update("insert into score_scheme(batch_id,period_type,dimension_version,version,status,effective_month,effective_quarter,exam_enabled,exam_weight,task_enabled,task_weight,mentor_enabled,mentor_weight,mentor_max_score,station_enabled,station_weight,training_enabled,training_weight,tech_manager_enabled,tech_manager_weight,tech_manager_max_score,defense_enabled,defense_weight,defense_scope,quarter_bonus_cap,quarter_deduction_cap,bonus_cap,deduction_cap,created_by) values(?,'QUARTER',2,2,'DRAFT',?,?,false,0,false,0,false,0,100,false,0,false,0,true,100,100,false,0,'QUARTER',10,10,10,10,?)",batch,YearMonth.of(2027,1).atDay(1),quarter,admin);quarterScheme=last();
  }
  @AfterEach void clear(){SecurityContextHolder.clearContext();RequestContextHolder.resetRequestAttributes();}

  @Test void applyPublishesImmediatelyAndGeneratesDraftsAndTasksIdempotently(){
    long schemeId=evaluations.applyTemplate(new EvaluationController.ApplyTemplateRequest(template,batch,month,null,true,null,null)).data();
    assertThat(db.queryForObject("select status from score_scheme where id=?",String.class,schemeId)).isEqualTo("PUBLISHED");
    assertThat(drafts("MONTH",month.toString())).isEqualTo(1);
    assertThat(tasks()).isEqualTo(1);
    assertThat(db.queryForObject("select count(*) from evaluation_rating_reviewer r join evaluation_rating_task t on t.id=r.task_id where t.employee_id=? and t.period_month=? and r.reviewer_user_id=? and r.status='ACTIVE'",Integer.class,employee,month.atDay(1),mentor)).isEqualTo(1);
    assignments.generateMonth(month,month.atEndOfMonth().atTime(23,59,59));
    evaluation.generateMonth(month);
    assertThat(drafts("MONTH",month.toString())).isEqualTo(1);
    assertThat(tasks()).isEqualTo(1);
    evaluations.applyTemplate(new EvaluationController.ApplyTemplateRequest(template,batch,month,null,true,null,null));
    assertThat(drafts("MONTH",month.toString())).isEqualTo(1);
    assertThat(tasks()).isEqualTo(1);
  }

  @Test void firstManualScoreCreatesDraftWhenItWasMissing(){
    db.update("delete from score_summary where employee_id=?",employee);
    login(mentor);
    evaluations.submitManual("TECH_MANAGER",employee,month,null,new BigDecimal("80"),"首次评分");
    assertThat(drafts("MONTH",month.toString())).isEqualTo(1);
    assertThat(db.queryForObject("select final_score from score_summary where employee_id=? and summary_type='MONTH' and period_key=? and status='DRAFT'",BigDecimal.class,employee,month.toString())).isEqualByComparingTo("80.00");
  }

  @Test void quarterPublishCreatesQuarterDraftAndScoringRepairsMissingDraft(){
    evaluations.publishScheme(quarterScheme);
    assertThat(drafts("QUARTER",quarter)).isEqualTo(1);
    assertThat(db.queryForObject("select count(*) from evaluation_rating_task where employee_id=? and period_month between ? and ?",Integer.class,employee,YearMonth.of(2027,1).atDay(1),YearMonth.of(2027,3).atEndOfMonth())).isZero();
    assertThat(db.queryForObject("select count(*) from evaluation_quarter_rating_task where employee_id=? and period_key=?",Integer.class,employee,quarter)).isEqualTo(1);
    assertThat(db.queryForObject("select count(*) from evaluation_quarter_rating_reviewer r join evaluation_quarter_rating_task t on t.id=r.task_id where t.employee_id=? and t.period_key=? and r.reviewer_user_id=? and r.status='ACTIVE'",Integer.class,employee,quarter,mentor)).isEqualTo(1);
    db.update("delete from score_summary where employee_id=? and summary_type='QUARTER'",employee);
    login(mentor);
    evaluations.submitQuarterComponent("TECH_MANAGER",new EvaluationController.QuarterComponentRequest(employee,quarter,null,new BigDecimal("85"),"季度评分"));
    assertThat(drafts("QUARTER",quarter)).isEqualTo(1);
    assertThat(db.queryForObject("select final_score from score_summary where employee_id=? and summary_type='QUARTER' and period_key=? and status='DRAFT'",BigDecimal.class,employee,quarter)).isEqualByComparingTo("85.00");
  }

  @Test void unassignedTaskBlocksEverySubmission(){
    db.update("insert into evaluation_rating_task(employee_id,period_month,component_type,scope_id,due_at,status,created_by,updated_by) values(?,?,'TECH_MANAGER',0,?,'ACTIVE',?,?)",employee,month.atDay(1),month.atEndOfMonth().atTime(23,59,59),admin,admin);
    login(mentor);
    assertThatThrownBy(()->evaluations.submitManual("TECH_MANAGER",employee,month,null,new BigDecimal("90"),"未分配任务"))
      .isInstanceOf(com.talent.platform.common.BusinessException.class)
      .hasMessageContaining("未分配给当前用户");
  }
}
