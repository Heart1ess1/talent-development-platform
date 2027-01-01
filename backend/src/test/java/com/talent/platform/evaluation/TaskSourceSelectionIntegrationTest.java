package com.talent.platform.evaluation;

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
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 任务成果维度取数口径（真实库 + 真实迁移）：与考试完全一致，只看方案里勾选了哪些任务成果，
 * 与任务落在哪个月无关；未勾选的任务既不取数、也不参与权重兜底。
 * 需要独立 MySQL 库：设置 ADJUSTMENT_TEST_DB_URL 后运行。
 */
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.MOCK)
@EnabledIfEnvironmentVariable(named="ADJUSTMENT_TEST_DB_URL",matches=".+")
class TaskSourceSelectionIntegrationTest {
  @DynamicPropertySource static void database(DynamicPropertyRegistry p){
    p.add("spring.datasource.url",()->System.getenv("ADJUSTMENT_TEST_DB_URL"));
    p.add("app.bootstrap.demo-users-enabled",()->false);
  }

  @Autowired JdbcTemplate db;
  @Autowired EvaluationService evaluation;
  @Autowired EvaluationController controller;
  @Autowired PermissionService permissions;

  String tag;
  long admin,batch,unit,employee,scheme;
  final YearMonth month=YearMonth.of(2027,7);

  void login(long id){
    RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(new MockHttpServletRequest()));
    SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(permissions.load(id),null,List.of()));
  }

  long last(){return db.queryForObject("select last_insert_id()",Long.class);}

  @BeforeEach void fixture(){
    tag="tsk-"+UUID.randomUUID().toString().substring(0,8);
    db.update("insert into sys_user(username,display_name,password_hash,role,must_change_password) values(?,?,'unused','ADMIN',false)",tag+"-a",tag+"-a");
    admin=last();
    db.update("insert into sys_user_role(user_id,role_code,is_primary,assigned_by) values(?,?,true,?)",admin,"ADMIN",admin);
    login(admin);
    db.update("insert into talent_batch(name) values(?)",tag);batch=last();
    db.update("insert into business_unit(name,enabled) values(?,true)",tag+"-板块");unit=last();
    db.update("insert into employee(employee_no,name,batch_id,business_unit_id,status) values(?,?,?,?,'ACTIVE')",tag+"-01",tag+"-01",batch,unit);
    employee=last();
    // 只启用任务成果维度（权重 100）的月度方案，便于直接读 task_score 核对口径。
    db.update("""
      insert into score_scheme(batch_id,period_type,dimension_version,version,status,effective_month,exam_enabled,exam_weight,task_enabled,task_weight,mentor_enabled,mentor_weight,mentor_max_score,station_enabled,station_weight,training_enabled,training_weight,skill_mentor_enabled,skill_mentor_weight,skill_mentor_max_score,tech_manager_enabled,tech_manager_weight,tech_manager_max_score,defense_enabled,defense_weight,defense_max_score,defense_scope,bonus_cap,deduction_cap,qualitative_enabled,qualitative_weight,qualitative_max_score,qualitative_adjust_k,created_by)
      values(?,'MONTH',2,1,'PUBLISHED',?,false,0,true,100,false,0,100,false,0,false,0,false,0,100,false,0,100,false,0,100,'MONTH',0,0,false,0,100,1.00,?)
      """,batch,month.atDay(1),admin);
    scheme=last();
  }

  @AfterEach void clear(){SecurityContextHolder.clearContext();RequestContextHolder.resetRequestAttributes();}

  /**
   * 建一个任务并分配给员工；deadline 决定任务归属月份（默认落在过去，便于判「未提交」）。
   * approvedScore=null 表示没有已通过提交。
   */
  private long task(String name,String deadline,String approvedScore){
    db.update("insert into challenge_task(title,description,deadline,created_by) values(?,?,?,?)",name,tag,deadline,admin);
    long challenge=last();
    db.update("insert into task_assignment(task_id,employee_id,status,assigned_by) values(?,?,?,?)",challenge,employee,approvedScore==null?"NOT_SUBMITTED":"SUBMITTED",admin);
    long assignment=last();
    if(approvedScore!=null)db.update("insert into task_submission(assignment_id,submission_version,status,score) values(?,1,'APPROVED',?)",assignment,Integer.valueOf(approvedScore));
    return challenge;
  }

  private void select(long sourceId,String weight){
    db.update("insert into score_scheme_source_weight(scheme_id,component_type,source_kind,source_id,weight) values(?,'TASK','TASK',?,?)",scheme,sourceId,new BigDecimal(weight));
  }

  private void generate(){evaluation.generateMonth(employee,month,evaluation.schemeFor(employee,month),null);}

  private BigDecimal taskScore(){return db.queryForObject("select task_score from score_summary where employee_id=? and summary_type='MONTH' and period_key=?",BigDecimal.class,employee,month.toString());}

  private String missing(){return db.queryForObject("select missing_items from score_summary where employee_id=? and summary_type='MONTH' and period_key=?",String.class,employee,month.toString());}

  private java.util.Map<?,?> taskItem(){
    var detail=controller.monthlyDetail(employee,month).data();
    return ((List<?>)detail.get("components")).stream()
      .map(raw->(java.util.Map<?,?>)raw).filter(item->"TASK".equals(item.get("code"))).findFirst().orElseThrow();
  }

  /** (a) 方案选了别个月份的任务：不再因为月份不同整场被忽略，照样算出分。 */
  @Test void taskFromAnotherMonthIsStillCounted(){
    long challenge=task(tag+"-上月任务","2026-11-10 23:59:59","90");
    select(challenge,"100");
    generate();

    assertThat(taskScore()).isEqualByComparingTo("90");
    String missing=missing();
    assertThat(missing==null||missing.isEmpty()).isTrue();
  }

  /** (b) 没勾选的任务有成绩也不计入，且不再作为「未配置来源」均分剩余权重（勾选 60% 归一为 100%）。 */
  @Test void unselectedTaskIsIgnoredAndTakesNoWeight(){
    long selected=task(tag+"-选中任务","2026-11-10 23:59:59","90");
    task(tag+"-未选任务","2026-11-10 23:59:59","30");
    select(selected,"60");
    generate();

    assertThat(taskScore()).isEqualByComparingTo("90");
    var item=taskItem();
    assertThat((List<?>)item.get("breakdown")).hasSize(1);
    assertThat(String.valueOf(((java.util.Map<?,?>)((List<?>)item.get("breakdown")).get(0)).get("weight"))).isEqualTo("100.00");
  }

  /** (c) 勾选两项只完成一项：未提交的按 0 分计入并标注，不把权重均分给已完成那项（90×70% + 0×30% = 63）。 */
  @Test void missingSelectedTaskCountsAsZeroAndIsMarked(){
    long done=task(tag+"-已完成","2026-11-10 23:59:59","90");
    long undone=task(tag+"-未提交","2026-11-15 23:59:59",null);
    select(done,"70");
    select(undone,"30");
    generate();

    assertThat(taskScore()).isEqualByComparingTo("63");
    var rows=(List<?>)taskItem().get("breakdown");
    var absentRow=rows.stream().map(raw->(java.util.Map<?,?>)raw)
      .filter(item->Long.valueOf(undone).equals(((Number)item.get("sourceId")).longValue())).findFirst().orElseThrow();
    assertThat(absentRow.get("status")).isEqualTo("ABSENT");
    assertThat(String.valueOf(absentRow.get("note"))).contains("未提交");
    assertThat(new BigDecimal(String.valueOf(absentRow.get("scorePercent")))).isEqualByComparingTo("0");
  }

  /** (d) 一个任务都没选但维度启用：明确提示「方案未选择任务成果」，不静默算出 0 分。 */
  @Test void noSelectedTaskReportsMissingReason(){
    task(tag+"-未配置任务","2026-11-10 23:59:59","90");
    generate();

    assertThat(taskScore()).isNull();
    assertThat(db.queryForObject("select final_score from score_summary where employee_id=? and summary_type='MONTH' and period_key=?",BigDecimal.class,employee,month.toString())).isNull();
    assertThat(missing()).contains("TASK");
    var item=taskItem();
    assertThat(String.valueOf(item.get("missingReason"))).contains("未选择任务成果");
    assertThat(item.get("sourceScore")).isNull();
  }

  /** (e) 任务窗口尚未结束：保持待生成（无缺项、不提前算 0），与考试未结束同一套处理。 */
  @Test void taskBeforeDeadlineStaysPendingInsteadOfZero(){
    long challenge=task(tag+"-未到期","2099-12-31 23:59:59",null);
    select(challenge,"100");
    generate();

    assertThat(taskScore()).isNull();
    assertThat(missing()).contains("TASK");
    var rows=(List<?>)taskItem().get("breakdown");
    var row=rows.stream().map(raw->(java.util.Map<?,?>)raw).findFirst().orElseThrow();
    assertThat(row.get("status")).isEqualTo("PENDING");
    assertThat(row.get("note")).isNull();
  }
}
