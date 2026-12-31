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
 * M4 算分落库（真实链路 + 真实迁移）：raw → 板块均值 → k 平衡 → 归一进综合分 → 写入 score_summary。
 * 覆盖 k=0/0.3/1、板块分组、单人成组、未打分不进分母、月季互不影响、已发布不重算、明细接口只给本人那一条。
 * 需要独立 MySQL 库：设置 QUALITATIVE_TEST_DB_URL 后运行。
 */
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.MOCK)
@EnabledIfEnvironmentVariable(named="QUALITATIVE_TEST_DB_URL",matches=".+")
class QualitativeScoringIntegrationTest {
  @DynamicPropertySource static void database(DynamicPropertyRegistry p){
    p.add("spring.datasource.url",()->System.getenv("QUALITATIVE_TEST_DB_URL"));
    p.add("app.bootstrap.demo-users-enabled",()->false);
  }

  @Autowired JdbcTemplate db;
  @Autowired EvaluationService evaluation;
  @Autowired QualitativeEvaluationService qualitative;
  @Autowired EvaluationController controller;
  @Autowired PermissionService permissions;

  String tag;
  long admin,reviewerA,reviewerB,batch,unitVehicle,unitRail;
  long employeeA,employeeB,employeeC,employeeD,monthScheme,quarterScheme;
  final YearMonth month=YearMonth.of(2027,12);
  final String quarterKey="2027-Q4";

  void login(long id){
    RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(new MockHttpServletRequest()));
    SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(permissions.load(id),null,List.of()));
  }

  long last(){return db.queryForObject("select last_insert_id()",Long.class);}

  long user(String suffix,String role){
    db.update("insert into sys_user(username,display_name,password_hash,role,must_change_password) values(?,?,'unused',?,false)",tag+suffix,tag+suffix,role);
    long id=last();
    db.update("insert into sys_user_role(user_id,role_code,is_primary,assigned_by) values(?,?,true,?)",id,role,id);
    return id;
  }

  long businessUnit(String suffix){
    db.update("insert into business_unit(name,enabled) values(?,true)",tag+suffix);
    return last();
  }

  long employee(String suffix,long unit,Long skillMentor){
    db.update("insert into employee(employee_no,name,batch_id,business_unit_id,status,skill_mentor_user_id) values(?,?,?,?, 'ACTIVE',?)",tag+suffix,tag+suffix,batch,unit,skillMentor);
    return last();
  }

  @BeforeEach void fixture(){
    tag="qm4-"+UUID.randomUUID().toString().substring(0,8);
    admin=user("-a","ADMIN");
    reviewerA=user("-r1","MENTOR");
    reviewerB=user("-r2","MENTOR");
    login(admin);
    db.update("insert into talent_batch(name) values(?)",tag);batch=last();
    unitVehicle=businessUnit("-机动车");
    unitRail=businessUnit("-城轨");
    employeeA=employee("-01",unitVehicle,reviewerA);
    employeeB=employee("-02",unitVehicle,null);
    employeeC=employee("-03",unitRail,null);
    employeeD=employee("-04",unitVehicle,null);
    monthlyScheme("1.00");
    quarterScheme("0.30");
  }

  @AfterEach void clear(){SecurityContextHolder.clearContext();RequestContextHolder.resetRequestAttributes();}

  /** 只启用定性评价（权重 100、满分 100、加扣分上限 0），综合分就等于平衡后的定性得分，便于逐位核对。 */
  private void monthlyScheme(String k){
    db.update("""
      insert into score_scheme(batch_id,period_type,dimension_version,version,status,effective_month,exam_enabled,exam_weight,task_enabled,task_weight,mentor_enabled,mentor_weight,mentor_max_score,station_enabled,station_weight,training_enabled,training_weight,skill_mentor_enabled,skill_mentor_weight,skill_mentor_max_score,tech_manager_enabled,tech_manager_weight,tech_manager_max_score,defense_enabled,defense_weight,defense_max_score,defense_scope,bonus_cap,deduction_cap,qualitative_enabled,qualitative_weight,qualitative_max_score,qualitative_adjust_k,created_by)
      values(?,'MONTH',2,1,'PUBLISHED',?,false,0,false,0,false,0,100,false,0,false,0,false,0,100,false,0,100,false,0,100,'MONTH',0,0,true,100,100,?,?)
      """,batch,month.atDay(1),new BigDecimal(k),admin);
    monthScheme=last();
  }

  private void quarterScheme(String k){
    db.update("""
      insert into score_scheme(batch_id,period_type,dimension_version,version,status,effective_month,effective_quarter,exam_enabled,exam_weight,task_enabled,task_weight,mentor_enabled,mentor_weight,mentor_max_score,station_enabled,station_weight,training_enabled,training_weight,skill_mentor_enabled,skill_mentor_weight,skill_mentor_max_score,tech_manager_enabled,tech_manager_weight,tech_manager_max_score,defense_enabled,defense_weight,defense_max_score,defense_scope,bonus_cap,deduction_cap,quarter_bonus_cap,quarter_deduction_cap,qualitative_enabled,qualitative_weight,qualitative_max_score,qualitative_adjust_k,created_by)
      values(?,'QUARTER',2,2,'PUBLISHED',?,?,false,0,false,0,false,0,100,false,0,false,0,false,0,100,false,0,100,false,0,100,'QUARTER',0,0,0,0,true,100,100,?,?)
      """,batch,YearMonth.of(2027,10).atDay(1),quarterKey,new BigDecimal(k),admin);
    quarterScheme=last();
  }

  private long monthTask(long employeeId){
    db.update("insert into evaluation_rating_task(employee_id,period_month,component_type,scope_id,status,created_by,updated_by) values(?,?,'QUALITATIVE',0,'ACTIVE',?,?)",employeeId,month.atDay(1),admin,admin);
    return last();
  }

  private long quarterTask(long employeeId){
    db.update("insert into evaluation_quarter_rating_task(employee_id,period_key,component_type,scope_id,status,created_by,updated_by) values(?,?,'QUALITATIVE',0,'ACTIVE',?,?)",employeeId,quarterKey,admin,admin);
    return last();
  }

  private void reviewer(long taskId,long userId,long assignedBy,boolean quarter){
    db.update(quarter
      ?"insert into evaluation_quarter_rating_reviewer(task_id,reviewer_user_id,status,assigned_by) values(?,?,'ACTIVE',?)"
      :"insert into evaluation_rating_reviewer(task_id,reviewer_user_id,status,assigned_by) values(?,?,'ACTIVE',?)",taskId,userId,assignedBy);
  }

  private void review(String taskType,long taskId,long reviewerId,String totalScore){
    db.update("insert into qualitative_review(task_type,task_id,reviewer_user_id,total_score,revision) values(?,?,?,?,1)",taskType,taskId,reviewerId,new BigDecimal(totalScore));
  }

  /** 机动车板块：A 两人评（80/90）→ raw 85；B 一人评 90；D 有任务但没人打分。城轨板块只有 C（70），单人成组。 */
  private void seedMonthlyReviews(){
    long taskA=monthTask(employeeA);
    reviewer(taskA,reviewerA,admin,false);reviewer(taskA,reviewerB,admin,false);
    review("MONTH",taskA,reviewerA,"80");review("MONTH",taskA,reviewerB,"90");
    long taskB=monthTask(employeeB);
    reviewer(taskB,reviewerB,admin,false);
    review("MONTH",taskB,reviewerB,"90");
    long taskC=monthTask(employeeC);
    reviewer(taskC,reviewerB,admin,false);
    review("MONTH",taskC,reviewerB,"70");
    long taskD=monthTask(employeeD);
    reviewer(taskD,reviewerA,admin,false);reviewer(taskD,reviewerB,admin,false);
  }

  private void seedQuarterReviews(){
    long taskA=quarterTask(employeeA);
    reviewer(taskA,reviewerA,admin,true);
    review("QUARTER",taskA,reviewerA,"60");
    long taskB=quarterTask(employeeB);
    reviewer(taskB,reviewerB,admin,true);
    review("QUARTER",taskB,reviewerB,"80");
    long taskC=quarterTask(employeeC);
    reviewer(taskC,reviewerB,admin,true);
    review("QUARTER",taskC,reviewerB,"90");
  }

  private void adjustK(String k){
    db.update("update score_scheme set qualitative_adjust_k=? where id=?",new BigDecimal(k),monthScheme);
    db.update("update score_scheme set qualitative_adjust_k=? where id=?",new BigDecimal(k),quarterScheme);
  }

  @SuppressWarnings("unchecked")
  private Map<String,Object> component(Map<String,Object> detail,String code){
    return ((List<Map<String,Object>>)detail.get("components")).stream().filter(x->code.equals(String.valueOf(x.get("code")))).findFirst().orElseThrow();
  }

  @Test void rawScoreAveragesOnlySubmittedReviewersAndUnitAverageSkipsUnscoredEmployees(){
    seedMonthlyReviews();
    Map<String,Object> a=evaluation.monthlyDetail(employeeA,month);
    Map<String,Object> item=component(a,"QUALITATIVE");
    assertThat((BigDecimal)item.get("rawScore")).isEqualByComparingTo("85.00");
    assertThat((BigDecimal)item.get("classAverage")).isEqualByComparingTo("87.50");
    assertThat(((Number)item.get("sampleCount")).intValue()).isEqualTo(2);
    assertThat((BigDecimal)item.get("balancedScore")).isEqualByComparingTo("85.00");
    assertThat(((Number)item.get("submittedCount")).intValue()).isEqualTo(2);
    assertThat(((Number)item.get("requiredCount")).intValue()).isEqualTo(2);
    assertThat((BigDecimal)a.get("finalScore")).isEqualByComparingTo("85.00");

    // 单人成组：c=raw，k 失效。
    Map<String,Object> c=component(evaluation.monthlyDetail(employeeC,month),"QUALITATIVE");
    assertThat((BigDecimal)c.get("classAverage")).isEqualByComparingTo("70.00");
    assertThat(((Number)c.get("sampleCount")).intValue()).isEqualTo(1);

    // 一个评分人都没交：进缺项，综合分为空；未打分者不进板块均值。
    Map<String,Object> d=evaluation.monthlyDetail(employeeD,month);
    Map<String,Object> dItem=component(d,"QUALITATIVE");
    assertThat(dItem.get("rawScore")).isNull();
    assertThat(((Number)dItem.get("requiredCount")).intValue()).isEqualTo(2);
    assertThat(((Number)dItem.get("pendingCount")).intValue()).isEqualTo(2);
    assertThat(d.get("finalScore")).isNull();
    @SuppressWarnings("unchecked") List<String> missing=(List<String>)d.get("missingItems");
    assertThat(missing).containsExactly("QUALITATIVE");
  }

  @Test void adjustKZeroThreeAndOneProduceTheExpectedFinalScores(){
    seedMonthlyReviews();
    assertThat(balance(employeeA,"1.00")).isEqualByComparingTo("85.00");
    assertThat(balance(employeeB,"1.00")).isEqualByComparingTo("90.00");

    assertThat(balance(employeeA,"0.30")).isEqualByComparingTo("86.75");
    assertThat(balance(employeeB,"0.30")).isEqualByComparingTo("88.25");
    assertThat(balance(employeeC,"0.30")).isEqualByComparingTo("70.00");

    assertThat(balance(employeeA,"0.00")).isEqualByComparingTo("87.50");
    assertThat(balance(employeeB,"0.00")).isEqualByComparingTo("87.50");
  }

  @Test void monthlyAndQuarterlyQualitativeScoresStayIndependent(){
    seedMonthlyReviews();
    seedQuarterReviews();
    adjustK("0.30");

    long monthlySummary=evaluation.generateMonth(employeeA,month,evaluation.schemeFor(employeeA,month),null);
    Map<String,Object> monthlyRow=db.queryForMap("select qualitative_score,final_score,component_snapshot from score_summary where id=?",monthlySummary);
    assertThat((BigDecimal)monthlyRow.get("qualitative_score")).isEqualByComparingTo("86.75");
    assertThat((BigDecimal)monthlyRow.get("final_score")).isEqualByComparingTo("86.75");
    String snapshot=String.valueOf(monthlyRow.get("component_snapshot"));
    assertThat(snapshot).contains("QUALITATIVE").contains("rawScore").contains("classAverage").contains("adjustK").contains("sampleCount");

    // 季度独立取数：A 的季度 raw 60（月度 85 不复用），机动车板块均值 70 → 70 + 0.3×(60−70) = 67.00。
    long quarterSummary=evaluation.writeQuarter(employeeA,quarterKey,evaluation.schemeById(quarterScheme),null);
    Map<String,Object> quarterRow=db.queryForMap("select qualitative_score,final_score,quarter_snapshot from score_summary where id=?",quarterSummary);
    assertThat((BigDecimal)quarterRow.get("qualitative_score")).isEqualByComparingTo("67.00");
    assertThat((BigDecimal)quarterRow.get("final_score")).isEqualByComparingTo("67.00");
    assertThat(component(evaluation.quarterDetail(employeeA,quarterKey),"QUALITATIVE").get("rawScore")).isEqualTo(new BigDecimal("60.00"));
    assertThat(component(evaluation.monthlyDetail(employeeA,month),"QUALITATIVE").get("rawScore")).isEqualTo(new BigDecimal("85.00"));
  }

  @Test void publishedSummaryIsNotRecalculatedWhenNewScoresArrive(){
    seedMonthlyReviews();
    adjustK("0.30");
    long summary=evaluation.generateMonth(employeeA,month,evaluation.schemeFor(employeeA,month),null);
    db.update("update score_summary set status='PUBLISHED' where id=?",summary);
    assertThat(evaluation.isLocked(employeeA,month)).isTrue();

    long taskA=db.queryForObject("select id from evaluation_rating_task where employee_id=? and component_type='QUALITATIVE' and period_month=?",Long.class,employeeA,month.atDay(1));
    review("MONTH",taskA,user("-r3","MENTOR"),"100");
    // 实时口径的 raw 已经变成 (80+90+100)/3 = 90，但已发布的汇总保持锁定时的 86.75。
    assertThat(component(evaluation.monthlyDetail(employeeA,month),"QUALITATIVE").get("rawScore")).isEqualTo(new BigDecimal("90.00"));

    evaluation.refreshDraftIfPresent(employeeA,month);
    assertThatThrownBy(()->evaluation.generateMonth(employeeA,month,evaluation.schemeFor(employeeA,month),null)).isInstanceOf(BusinessException.class);
    Map<String,Object> row=db.queryForMap("select qualitative_score,final_score from score_summary where id=?",summary);
    assertThat((BigDecimal)row.get("qualitative_score")).isEqualByComparingTo("86.75");
    assertThat((BigDecimal)row.get("final_score")).isEqualByComparingTo("86.75");
    assertThat(db.queryForObject("select count(*) from score_summary where employee_id=? and summary_type='MONTH' and period_key=? and status='DRAFT'",Integer.class,employeeA,month.toString())).isZero();
  }

  @Test void detailEndpointShowsEveryReviewerOnlyToManagers(){
    seedMonthlyReviews();
    Map<String,Object> asAdmin=controller.qualitativeDetail(employeeA,"MONTH",month,null).data();
    assertThat((List<?>)asAdmin.get("reviewers")).hasSize(2);
    assertThat((BigDecimal)asAdmin.get("rawScore")).isEqualByComparingTo("85.00");
    assertThat((BigDecimal)asAdmin.get("classAverage")).isEqualByComparingTo("87.50");
    assertThat((BigDecimal)asAdmin.get("finalScore")).isEqualByComparingTo("85.00");

    login(reviewerA);
    Map<String,Object> asMentor=controller.qualitativeDetail(employeeA,"MONTH",month,null).data();
    @SuppressWarnings("unchecked") List<Map<String,Object>> mine=(List<Map<String,Object>>)asMentor.get("reviewers");
    assertThat(mine).hasSize(1);
    assertThat(((Number)mine.get(0).get("reviewerUserId")).longValue()).isEqualTo(reviewerA);
    assertThat((BigDecimal)mine.get(0).get("totalScore")).isEqualByComparingTo("80.00");
  }

  /** 综合分只由定性一维构成（权重 100、加扣分上限 0），因此综合分即平衡后的定性得分。 */
  private BigDecimal balance(long employeeId,String k){
    adjustK(k);
    Object score=evaluation.monthlyDetail(employeeId,month).get("finalScore");
    return score==null?null:(BigDecimal)score;
  }
}
