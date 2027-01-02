package com.talent.platform.evaluation;

import com.talent.platform.common.BusinessException;
import com.talent.platform.security.PermissionService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 方案作废与重新应用（真实库）：删除非草稿方案必须级联失效它生成的评分任务、评分人与未发布草稿，
 * 同一批次 + 期间 + 板块因此可以重新应用；重新应用时再清掉已删除方案的残留，且不误删其它板块的正常任务。
 * 需要独立 MySQL 库：设置 ADJUSTMENT_TEST_DB_URL 后运行。
 */
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.MOCK)
@EnabledIfEnvironmentVariable(named="ADJUSTMENT_TEST_DB_URL",matches=".+")
class SchemeDeletionCascadeIntegrationTest {
  @DynamicPropertySource static void database(DynamicPropertyRegistry p){
    p.add("spring.datasource.url",()->System.getenv("ADJUSTMENT_TEST_DB_URL"));
    p.add("app.bootstrap.demo-users-enabled",()->false);
  }

  @Autowired JdbcTemplate db;
  @Autowired EvaluationController controller;
  @Autowired EvaluationAssignmentController assignments;
  @Autowired PermissionService permissions;

  String tag;
  long admin,mentor,batch,unitA,unitB,employeeA,employeeB,employeeC,monthTemplate,quarterTemplate;
  final YearMonth month=YearMonth.of(2027,8);
  final YearMonth quarterStart=YearMonth.of(2027,4);
  final String quarter="2027-Q2";

  void login(long id){
    RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(new MockHttpServletRequest()));
    SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(permissions.load(id),null,List.of()));
  }

  long last(){return db.queryForObject("select last_insert_id()",Long.class);}

  long user(String suffix,String role){
    db.update("insert into sys_user(username,display_name,password_hash,role,must_change_password) values(?,?,'unused',?,false)",tag+suffix,tag+suffix,role);
    long id=last();db.update("insert into sys_user_role(user_id,role_code,is_primary,assigned_by) values(?,?,true,?)",id,role,id);return id;
  }

  @BeforeEach void fixture(){
    tag="del-"+UUID.randomUUID().toString().substring(0,8);
    admin=user("-a","ADMIN");mentor=user("-m","MENTOR");
    login(admin);
    db.update("insert into talent_batch(name) values(?)",tag);batch=last();
    db.update("insert into business_unit(name,enabled) values(?,true)",tag+"-城轨");unitA=last();
    db.update("insert into business_unit(name,enabled) values(?,true)",tag+"-机车");unitB=last();
    db.update("insert into employee(employee_no,name,batch_id,business_unit_id,status,mentor_user_id) values(?,?,?,?,'ACTIVE',?)",tag+"-A",tag+"-A",batch,unitA,mentor);employeeA=last();
    db.update("insert into employee(employee_no,name,batch_id,business_unit_id,status,mentor_user_id) values(?,?,?,?,'ACTIVE',?)",tag+"-B",tag+"-B",batch,unitB,mentor);employeeB=last();
    db.update("insert into employee(employee_no,name,batch_id,business_unit_id,status,mentor_user_id) values(?,?,?,?,'ACTIVE',?)",tag+"-C",tag+"-C",batch,unitA,mentor);employeeC=last();
    monthTemplate=template("月","MONTH");
    quarterTemplate=template("季","QUARTER");
  }

  @AfterEach void clear(){SecurityContextHolder.clearContext();RequestContextHolder.resetRequestAttributes();}

  /** 八维模板：只启用技管老师评价（评分人取 employee.mentor_user_id），发布后一定能自动生成任务与评分人。 */
  private long template(String suffix,String periodType){
    db.update("""
      insert into evaluation_template(name,period_type,status,dimension_version,exam_enabled,exam_weight,task_enabled,task_weight,mentor_enabled,mentor_weight,station_enabled,station_weight,training_enabled,training_weight,tech_manager_enabled,tech_manager_weight,tech_manager_max_score,created_by,updated_by)
      values(?,?,'ACTIVE',2,false,0,false,0,false,0,false,0,false,0,true,100,100,?,?)
      """,tag+"-"+suffix+"模板",periodType,admin,admin);
    return last();
  }

  private long apply(long templateId,YearMonth effective,Long unit,boolean publish){
    return controller.applyTemplate(new EvaluationController.ApplyTemplateRequest(templateId,batch,effective,null,publish,null,unit)).data();
  }

  private String taskStatus(long employee,YearMonth period){
    return db.queryForObject("select t.status from evaluation_rating_task t join employee e on e.id=t.employee_id where t.employee_id=? and t.period_month=? and t.component_type='TECH_MANAGER'",String.class,employee,period.atDay(1));
  }

  private List<Map<String,Object>> myMonthTasks(YearMonth period){return assignments.mine(period,null,"MONTH",null,null).data();}
  private List<Map<String,Object>> myQuarterTasks(String key){return assignments.mine(null,key,"QUARTER",null,null).data();}

  /** (a) 旧方案作废后同批次同期间同板块可以重新应用；在用方案仍然占位。 */
  @Test void deletedSchemeCanBeReappliedForTheSameBusinessUnit(){
    long first=apply(monthTemplate,month,unitA,true);
    assertThat(db.queryForObject("select status from score_scheme where id=?",String.class,first)).isEqualTo("PUBLISHED");
    assertThatThrownBy(()->apply(monthTemplate,month,unitA,true))
      .isInstanceOf(BusinessException.class).hasMessageContaining("已经应用过方案");

    controller.deleteScheme(first);
    assertThat(db.queryForObject("select status from score_scheme where id=?",String.class,first)).isEqualTo("DELETED");

    long second=apply(monthTemplate,month,unitA,true);
    assertThat(second).isNotEqualTo(first);
    assertThat(db.queryForObject("select status from score_scheme where id=?",String.class,second)).isEqualTo("PUBLISHED");
    assertThat(taskStatus(employeeA,month)).isEqualTo("ACTIVE");
  }

  /** (b) 删除已发布的季度方案：任务关闭、评分人移出、草稿清理，导师端不再出现这些废任务。 */
  @Test void deletingPublishedQuarterSchemeClosesTasksAndHidesMentorTodo(){
    long scheme=apply(quarterTemplate,quarterStart,unitA,true);
    Long taskId=db.queryForObject("select id from evaluation_quarter_rating_task where employee_id=? and period_key=? and component_type='TECH_MANAGER'",Long.class,employeeA,quarter);
    assertThat(db.queryForObject("select status from evaluation_quarter_rating_task where id=?",String.class,taskId)).isEqualTo("ACTIVE");
    assertThat(db.queryForObject("select count(*) from evaluation_quarter_rating_reviewer where task_id=? and reviewer_user_id=? and status='ACTIVE'",Integer.class,taskId,mentor)).isEqualTo(1);
    assertThat(db.queryForObject("select count(*) from score_summary where employee_id=? and summary_type='QUARTER' and period_key=? and status='DRAFT'",Integer.class,employeeA,quarter)).isEqualTo(1);

    login(mentor);
    assertThat(myQuarterTasks(quarter)).extracting(row->row.get("component_type")).contains("TECH_MANAGER");

    login(admin);
    controller.deleteScheme(scheme);
    assertThat(db.queryForObject("select status from evaluation_quarter_rating_task where id=?",String.class,taskId)).isEqualTo("CLOSED");
    assertThat(db.queryForObject("select status from evaluation_quarter_rating_reviewer where task_id=? and reviewer_user_id=?",String.class,taskId,mentor)).isEqualTo("REMOVED");
    assertThat(db.queryForObject("select removed_at from evaluation_quarter_rating_reviewer where task_id=? and reviewer_user_id=?",Object.class,taskId,mentor)).isNotNull();
    assertThat(db.queryForObject("select count(*) from score_summary where employee_id=? and summary_type='QUARTER' and period_key=? and status<>'PUBLISHED'",Integer.class,employeeA,quarter)).isZero();
    // 审计日志保留：删除动作本身仍可追溯。
    assertThat(db.queryForObject("select count(*) from operation_log where action='DELETE_SCORE_SCHEME' and target_id=?",Integer.class,scheme)).isEqualTo(1);

    login(mentor);
    assertThat(myQuarterTasks(quarter)).isEmpty();
  }

  /** (c) 重新应用时清理已删除方案的残留任务与评分人，但不误删其它板块的正常任务与已发布成绩。 */
  @Test void reapplyingSchemePurgesResidueOnDeletedSchemeWithoutTouchingOthers(){
    long schemeA=apply(monthTemplate,month,unitA,true);
    long schemeB=apply(monthTemplate,month,unitB,true);
    assertThat(taskStatus(employeeA,month)).isEqualTo("ACTIVE");
    assertThat(taskStatus(employeeB,month)).isEqualTo("ACTIVE");

    controller.deleteScheme(schemeA);
    assertThat(taskStatus(employeeB,month)).isEqualTo("ACTIVE");

    // 模拟上线前的生产残留：方案已删，任务与评分人却仍是 ACTIVE。
    db.update("update evaluation_rating_task set status='ACTIVE' where employee_id=?",employeeA);
    db.update("update evaluation_rating_reviewer r join evaluation_rating_task t on t.id=r.task_id set r.status='ACTIVE',r.removed_at=null where t.employee_id=?",employeeA);
    // 已发布成绩快照挂在被删方案上，必须原样保留。
    db.update("insert into score_summary(employee_id,summary_type,period_key,version,scheme_id,status,published_at) values(?,'MONTH',?,1,?,'PUBLISHED',now())",employeeA,month.minusMonths(1).toString(),schemeA);

    long reapplied=apply(monthTemplate,month,unitA,false);
    assertThat(db.queryForObject("select count(*) from evaluation_rating_task where employee_id=?",Integer.class,employeeA)).isZero();
    assertThat(taskStatus(employeeB,month)).isEqualTo("ACTIVE");
    assertThat(db.queryForObject("select count(*) from score_summary where scheme_id=? and status='PUBLISHED'",Integer.class,schemeA)).isEqualTo(1);

    // 清理之后重新发布能按新方案重新生成任务，导师端重新拿到待办。
    controller.publishScheme(reapplied);
    assertThat(db.queryForObject("select status from score_scheme where id=?",String.class,reapplied)).isEqualTo("PUBLISHED");
    assertThat(taskStatus(employeeA,month)).isEqualTo("ACTIVE");
    assertThat(db.queryForObject("select count(*) from score_scheme where id=?",Integer.class,schemeB)).isEqualTo(1);
    login(mentor);
    assertThat(myMonthTasks(month)).extracting(row->row.get("employee_id")).contains(employeeA,employeeB);
  }

  /** (d) 已有真实评分明细时删除被拦截，且数据零变化（方案、任务、评分人、草稿、明细、审计都不动）。 */
  @Test void deletingSchemeWithSubmittedDetailsIsRejected(){
    long scheme=apply(monthTemplate,month,unitA,true);
    // 一条人工评分明细 + 一条定性打分（定性按 task_id 关联，最容易被误删）。
    db.update("insert into monthly_evaluation(employee_id,period_month,evaluator_type,scope_id,evaluator_user_id,score,comment,submitted_at) values(?,?,'TECH_MANAGER',0,?,88,'旧方案已提交',now())",employeeC,month.atDay(1),mentor);
    db.update("insert into evaluation_rating_task(employee_id,period_month,component_type,scope_id,status,created_by,updated_by) values(?,?,'QUALITATIVE',0,'ACTIVE',?,?)",employeeC,month.atDay(1),admin,admin);
    long qualitativeTask=db.queryForObject("select id from evaluation_rating_task where employee_id=? and period_month=? and component_type='QUALITATIVE'",Long.class,employeeC,month.atDay(1));
    db.update("insert into qualitative_review(task_type,task_id,reviewer_user_id,total_score,comment) values('MONTH',?,?,91,'旧方案定性提交')",qualitativeTask,mentor);

    assertThatThrownBy(()->controller.deleteScheme(scheme))
      .isInstanceOf(BusinessException.class).hasMessageContaining("评分明细").hasMessageContaining("不能删除");

    // 零变化：方案仍 PUBLISHED、任务与评分人仍 ACTIVE、草稿还在、明细原样、没有删除审计。
    assertThat(db.queryForObject("select status from score_scheme where id=?",String.class,scheme)).isEqualTo("PUBLISHED");
    assertThat(taskStatus(employeeC,month)).isEqualTo("ACTIVE");
    assertThat(db.queryForObject("select r.status from evaluation_rating_reviewer r join evaluation_rating_task t on t.id=r.task_id where t.employee_id=? and t.component_type='TECH_MANAGER'",String.class,employeeC)).isEqualTo("ACTIVE");
    assertThat(db.queryForObject("select count(*) from score_summary where employee_id=? and summary_type='MONTH' and period_key=? and status='DRAFT'",Integer.class,employeeC,month.toString())).isEqualTo(1);
    assertThat(db.queryForObject("select total_score from qualitative_review where task_type='MONTH' and task_id=?",BigDecimal.class,qualitativeTask)).isEqualByComparingTo("91");
    assertThat(db.queryForObject("select score from monthly_evaluation where employee_id=? and evaluator_type='TECH_MANAGER'",BigDecimal.class,employeeC)).isEqualByComparingTo("88");
    assertThat(db.queryForObject("select count(*) from operation_log where action='DELETE_SCORE_SCHEME' and target_id=?",Integer.class,scheme)).isZero();
    // 导师端待办也还在。
    login(mentor);
    assertThat(myMonthTasks(month)).extracting(row->row.get("employee_id")).contains(employeeC);
  }

  /** (e) 历史残留（方案已删但任务上带评分明细）重新应用时同样拦截，不静默把明细变成孤儿。 */
  @Test void reapplyingSchemeOverResidueWithSubmittedDetailsIsRejected(){
    long scheme=apply(monthTemplate,month,unitA,true);
    db.update("insert into monthly_evaluation(employee_id,period_month,evaluator_type,scope_id,evaluator_user_id,score,comment,submitted_at) values(?,?,'TECH_MANAGER',0,?,77,'历史已提交',now())",employeeC,month.atDay(1),mentor);
    // 模拟上线前的生产残留：方案被直接改成 DELETED，任务仍是 ACTIVE 且带着明细。
    db.update("update score_scheme set status='DELETED' where id=?",scheme);

    assertThatThrownBy(()->apply(monthTemplate,month,unitA,false))
      .isInstanceOf(BusinessException.class).hasMessageContaining("评分明细").hasMessageContaining("不能直接重新应用");
    assertThat(db.queryForObject("select score from monthly_evaluation where employee_id=? and evaluator_type='TECH_MANAGER'",BigDecimal.class,employeeC)).isEqualByComparingTo("77");
    assertThat(taskStatus(employeeC,month)).isEqualTo("ACTIVE");
  }
}
