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
 * 考试维度取数口径（真实库 + 真实迁移）：只看方案里勾选了哪几场考试，与考试落在哪个月无关。
 * 四条用例分别覆盖：别的月份的考试仍算分、没选的考试不计入、只参加一场时剩余权重均分、一场都没选时的缺项提示。
 * 需要独立 MySQL 库：设置 ADJUSTMENT_TEST_DB_URL 后运行。
 */
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.MOCK)
@EnabledIfEnvironmentVariable(named="ADJUSTMENT_TEST_DB_URL",matches=".+")
class ExamSourceSelectionIntegrationTest {
  @DynamicPropertySource static void database(DynamicPropertyRegistry p){
    p.add("spring.datasource.url",()->System.getenv("ADJUSTMENT_TEST_DB_URL"));
    p.add("app.bootstrap.demo-users-enabled",()->false);
  }

  @Autowired JdbcTemplate db;
  @Autowired EvaluationService evaluation;
  @Autowired EvaluationController controller;
  @Autowired PermissionService permissions;

  String tag;
  long admin,batch,unit,employee,paper,question,scheme;
  final YearMonth month=YearMonth.of(2027,7);

  void login(long id){
    RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(new MockHttpServletRequest()));
    SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(permissions.load(id),null,List.of()));
  }

  long last(){return db.queryForObject("select last_insert_id()",Long.class);}

  @BeforeEach void fixture(){
    tag="exm-"+UUID.randomUUID().toString().substring(0,8);
    db.update("insert into sys_user(username,display_name,password_hash,role,must_change_password) values(?,?,'unused','ADMIN',false)",tag+"-a",tag+"-a");
    admin=last();
    db.update("insert into sys_user_role(user_id,role_code,is_primary,assigned_by) values(?,?,true,?)",admin,"ADMIN",admin);
    login(admin);
    db.update("insert into talent_batch(name) values(?)",tag);batch=last();
    db.update("insert into business_unit(name,enabled) values(?,true)",tag+"-板块");unit=last();
    db.update("insert into employee(employee_no,name,batch_id,business_unit_id,status) values(?,?,?,?,'ACTIVE')",tag+"-01",tag+"-01",batch,unit);
    employee=last();
    // 只启用考试维度（权重 100）的月度方案，便于直接读 exam_score 核对口径。
    db.update("""
      insert into score_scheme(batch_id,period_type,dimension_version,version,status,effective_month,exam_enabled,exam_weight,task_enabled,task_weight,mentor_enabled,mentor_weight,mentor_max_score,station_enabled,station_weight,training_enabled,training_weight,skill_mentor_enabled,skill_mentor_weight,skill_mentor_max_score,tech_manager_enabled,tech_manager_weight,tech_manager_max_score,defense_enabled,defense_weight,defense_max_score,defense_scope,bonus_cap,deduction_cap,qualitative_enabled,qualitative_weight,qualitative_max_score,qualitative_adjust_k,created_by)
      values(?,'MONTH',2,1,'PUBLISHED',?,true,100,false,0,false,0,100,false,0,false,0,false,0,100,false,0,100,false,0,100,'MONTH',0,0,false,0,100,1.00,?)
      """,batch,month.atDay(1),admin);
    scheme=last();
    db.update("insert into exam_paper(name,created_by) values(?,?)",tag,admin);paper=last();
    db.update("insert into exam_question_bank(name,enabled,created_by) values(?,true,?)",tag+"-题库",admin);long bank=last();
    db.update("insert into question_bank(bank_id,question_type,stem,default_score,created_by) values(?,'SINGLE','题目',100,?)",bank,admin);question=last();
    db.update("insert into exam_paper_question(paper_id,question_id,score,sort_order) values(?,?,100,1)",paper,question);
  }

  @AfterEach void clear(){SecurityContextHolder.clearContext();RequestContextHolder.resetRequestAttributes();}

  /** 建一场已发布考试并把员工安排进去；scoreMonth 决定考试归属月份（考试窗口固定在过去的 2026-01，便于判缺考）。 */
  private long exam(String name,YearMonth scoreMonth,String publishedScore){
    db.update("insert into exam_plan(paper_id,name,starts_at,ends_at,duration_minutes,score_month,status,created_by) values(?,?,'2026-01-01 09:00:00','2026-01-02 09:00:00',60,?,'PUBLISHED',?)",
      paper,name,scoreMonth.atDay(1),admin);
    long plan=last();
    db.update("insert into exam_assignment(plan_id,employee_id,assigned_by,score_month) values(?,?,?,?)",plan,employee,admin,scoreMonth.atDay(1));
    if(publishedScore!=null){
      db.update("insert into exam_attempt(plan_id,employee_id,attempt_no,status,deadline_at,total_score,published) values(?,?,1,'GRADED','2026-01-02 09:00:00',?,true)",plan,employee,new BigDecimal(publishedScore));
    }
    return plan;
  }

  private void select(String kind,long sourceId,String weight){
    db.update("insert into score_scheme_source_weight(scheme_id,component_type,source_kind,source_id,weight) values(?,'EXAM',?,?,?)",scheme,kind,sourceId,new BigDecimal(weight));
  }

  private void generate(){evaluation.generateMonth(employee,month,evaluation.schemeFor(employee,month),null);}

  private BigDecimal examScore(){return db.queryForObject("select exam_score from score_summary where employee_id=? and summary_type='MONTH' and period_key=?",BigDecimal.class,employee,month.toString());}

  /** (a) 方案选了上个月的考试：不再因为月份不同整场被忽略，照样算出分。 */
  @Test void examFromAnotherMonthIsStillCounted(){
    long plan=exam(tag+"-上月考试",month.minusMonths(1),"90");
    select("PLAN",plan,"100");
    generate();

    assertThat(examScore()).isEqualByComparingTo("90");
    String missing=db.queryForObject("select missing_items from score_summary where employee_id=? and summary_type='MONTH' and period_key=?",String.class,employee,month.toString());
    assertThat(missing==null||missing.isEmpty()).isTrue();
  }

  /** (b) 没勾选的考试即使有成绩也不计入：只按勾选的那场算。 */
  @Test void unselectedExamScoreIsIgnored(){
    long selected=exam(tag+"-选中考试",month,"90");
    exam(tag+"-未选考试",month,"30");
    select("PLAN",selected,"100");
    generate();

    assertThat(examScore()).isEqualByComparingTo("90");
  }

  /** (c) 勾选过但缺考的场次按 0 分计入并标注缺考：80×60% + 0×40% = 48，不把 40% 均分给另一场。 */
  @Test void absentSelectedExamCountsAsZeroAndIsMarked(){
    long attended=exam(tag+"-参加了",month,"80");
    long absent=exam(tag+"-没参加",month,null);
    db.update("delete from exam_assignment where plan_id=?",absent);
    select("PLAN",attended,"60");
    select("PLAN",absent,"40");
    generate();

    assertThat(examScore()).isEqualByComparingTo("48");
    var detail=controller.monthlyDetail(employee,month).data();
    var examItem=((List<?>)detail.get("components")).stream()
      .map(raw->(java.util.Map<?,?>)raw).filter(item->"EXAM".equals(item.get("code"))).findFirst().orElseThrow();
    var absentRow=((List<?>)examItem.get("breakdown")).stream()
      .map(raw->(java.util.Map<?,?>)raw).filter(item->Long.valueOf(absent).equals(((Number)item.get("sourceId")).longValue())).findFirst().orElseThrow();
    assertThat(absentRow.get("status")).isEqualTo("ABSENT");
    assertThat(String.valueOf(absentRow.get("note"))).contains("缺考");
    assertThat(new BigDecimal(String.valueOf(absentRow.get("scorePercent")))).isEqualByComparingTo("0");
  }

  /** (d) 一场都没选但维度启用：明确提示「方案未选择考试场次」，不静默算出 0 分。 */
  @Test void noSelectedExamReportsMissingReason(){
    exam(tag+"-未配置考试",month,"90");
    generate();

    assertThat(examScore()).isNull();
    assertThat(db.queryForObject("select final_score from score_summary where employee_id=? and summary_type='MONTH' and period_key=?",BigDecimal.class,employee,month.toString())).isNull();
    assertThat(db.queryForObject("select missing_items from score_summary where employee_id=? and summary_type='MONTH' and period_key=?",String.class,employee,month.toString())).contains("EXAM");
    var detail=controller.monthlyDetail(employee,month).data();
    var examItem=((List<?>)detail.get("components")).stream()
      .map(raw->(java.util.Map<?,?>)raw).filter(item->"EXAM".equals(item.get("code"))).findFirst().orElseThrow();
    assertThat(String.valueOf(examItem.get("missingReason"))).contains("未选择考试场次");
    assertThat(examItem.get("sourceScore")).isNull();
  }
}
