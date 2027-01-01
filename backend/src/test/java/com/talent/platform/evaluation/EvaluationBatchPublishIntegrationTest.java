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

import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 结果中心「一键发布」的真实链路（真实库 + 真实迁移）：按「按场次浏览」的筛选整批发布草稿。
 * <p>三条口径：① 全部可发布时一次全部发布；② 只要有一个人缺项，整批一条都不发布且清单命中本人；
 * ③ 已发布的人跳过、不算失败。
 * <p>②是原子性反证：把实现改成逐人各自提交后，先发布的那条会留在 PUBLISHED，本用例立刻失败。
 * <p>需要独立 MySQL 库：设置 EVALUATION_BATCH_TEST_DB_URL 后运行。
 */
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.MOCK)
@EnabledIfEnvironmentVariable(named="EVALUATION_BATCH_TEST_DB_URL",matches=".+")
class EvaluationBatchPublishIntegrationTest {
  @DynamicPropertySource static void database(DynamicPropertyRegistry p){
    p.add("spring.datasource.url",()->System.getenv("EVALUATION_BATCH_TEST_DB_URL"));
    p.add("app.bootstrap.demo-users-enabled",()->false);
  }

  @Autowired JdbcTemplate db;
  @Autowired EvaluationService evaluation;
  @Autowired EvaluationController controller;
  @Autowired PermissionService permissions;

  String tag;
  long admin,batch,unit;
  final YearMonth month=YearMonth.of(2027,8);

  void login(long id){
    RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(new MockHttpServletRequest()));
    SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(permissions.load(id),null,List.of()));
  }

  long last(){return db.queryForObject("select last_insert_id()",Long.class);}

  @BeforeEach void fixture(){
    tag="qbp-"+UUID.randomUUID().toString().substring(0,8);
    db.update("insert into sys_user(username,display_name,password_hash,role,must_change_password) values(?,?,'unused','ADMIN',false)",tag+"-a",tag+"-a");
    admin=last();
    db.update("insert into sys_user_role(user_id,role_code,is_primary,assigned_by) values(?,'ADMIN',true,?)",admin,admin);
    login(admin);
    db.update("insert into talent_batch(name) values(?)",tag);batch=last();
    db.update("insert into business_unit(name,enabled) values(?,true)",tag+"-板块");unit=last();
    // 只有定性评价的月度方案（权重 100）：有评分人提交的人可发布，没有提交的人缺项 QUALITATIVE。
    db.update("""
      insert into score_scheme(batch_id,period_type,dimension_version,version,status,effective_month,exam_enabled,exam_weight,task_enabled,task_weight,mentor_enabled,mentor_weight,mentor_max_score,station_enabled,station_weight,training_enabled,training_weight,skill_mentor_enabled,skill_mentor_weight,skill_mentor_max_score,tech_manager_enabled,tech_manager_weight,tech_manager_max_score,defense_enabled,defense_weight,defense_max_score,defense_scope,bonus_cap,deduction_cap,qualitative_enabled,qualitative_weight,qualitative_max_score,qualitative_adjust_k,created_by)
      values(?,'MONTH',2,1,'PUBLISHED',?,false,0,false,0,false,0,100,false,0,false,0,false,0,100,false,0,100,false,0,100,'MONTH',10,10,true,100,100,1.00,?)
      """,batch,month.atDay(1),admin);
  }

  @AfterEach void clear(){SecurityContextHolder.clearContext();RequestContextHolder.resetRequestAttributes();}

  long person(String suffix){
    String no=tag+"-"+suffix,name=tag+"-姓名"+suffix;
    db.update("insert into employee(employee_no,name,batch_id,business_unit_id,status) values(?,?,?,?,'ACTIVE')",no,name,batch,unit);
    return last();
  }

  /** 造一条定性评价提交（80 分），让人可以发布。 */
  void review(long employee){review(employee,"80");}
  void review(long employee,String score){
    db.update("insert into evaluation_rating_task(employee_id,period_month,component_type,scope_id,status,created_by,updated_by) values(?,?,'QUALITATIVE',0,'ACTIVE',?,?)",employee,month.atDay(1),admin,admin);
    long task=last();
    db.update("insert into evaluation_rating_reviewer(task_id,reviewer_user_id,status,assigned_by) values(?,?,'ACTIVE',?)",task,admin,admin);
    db.update("insert into qualitative_review(task_type,task_id,reviewer_user_id,total_score,revision) values('MONTH',?,?,?,1)",task,admin,score);
  }

  /** 生成该员工当月草稿，返回汇总 id。 */
  long draft(long employee){
    evaluation.generateMonth(employee,month,evaluation.schemeFor(employee,month),null);
    return db.queryForObject("select id from score_summary where employee_id=? and summary_type='MONTH' and period_key=? and status='DRAFT'",Long.class,employee,month.toString());
  }

  String status(long employee){
    return db.queryForObject("select status from score_summary where employee_id=? and summary_type='MONTH' and period_key=?",String.class,employee,month.toString());
  }

  String grade(long employee){
    return db.queryForObject("select m.grade from monthly_performance_member m join monthly_performance_group g on g.id=m.group_id join score_summary s on s.id=m.summary_id where s.employee_id=? and g.status='PUBLISHED'",String.class,employee);
  }

  @SuppressWarnings("unchecked") List<Map<String,Object>> settlements(Map<String,Object> result){
    return (List<Map<String,Object>>)result.get("gradeSettlements");
  }

  @Test void publishesGradesTogetherWithScores(){
    long first=person("01"),second=person("02");
    review(first,"90");review(second,"80");
    draft(first);draft(second);

    Map<String,Object> result=controller.publishBatch("MONTH",month,null,batch,null,null,null,null,null).data();

    assertThat(result).containsEntry("published",2);
    assertThat(status(first)).isEqualTo("PUBLISHED");assertThat(status(second)).isEqualTo("PUBLISHED");
    assertThat(grade(first)).isEqualTo("A");assertThat(grade(second)).isEqualTo("B");
    assertThat(settlements(result)).hasSize(1);
    assertThat(settlements(result).get(0)).containsEntry("targets",List.of(1,1,0)).containsEntry("actual",List.of(1,1,0)).containsEntry("tieExpanded",false);
    // 发布即生效：结果中心「按场次浏览」直接读到等级，不需要再去绩效划分页点发布。
    var roster=controller.summaryRoster("MONTH",month,null,batch,null,null,null).data();
    assertThat(roster).filteredOn(row->"PUBLISHED".equals(row.get("status"))).extracting(row->row.get("grade")).containsExactlyInAnyOrder("A","B");
  }

  @Test void tiedScoresExpandTheTopGradeAndSaySo(){
    long first=person("01"),second=person("02");
    review(first,"80");review(second,"80");
    draft(first);draft(second);

    Map<String,Object> result=controller.publishBatch("MONTH",month,null,batch,null,null,null,null,null).data();

    assertThat(settlements(result).get(0)).containsEntry("targets",List.of(1,1,0)).containsEntry("actual",List.of(2,0,0)).containsEntry("tieExpanded",true);
    assertThat(grade(first)).isEqualTo("A");assertThat(grade(second)).isEqualTo("A");
  }

  @Test void unpublishedCohortMemberBlocksGradeSettlementAndRollsBackScores(){
    long first=person("01"),second=person("02");
    review(first,"90");review(second,"80");
    draft(first);draft(second);

    // 只发 01：02 的本月成绩仍是草稿，等级无法结算，整批（含已发的成绩）回滚。
    assertThatThrownBy(()->controller.publishBatch("MONTH",month,null,batch,null,null,tag+"-01",null,null))
      .isInstanceOf(BusinessException.class)
      .hasMessageContaining("整批未发布")
      .hasMessageContaining(tag+"-姓名02")
      .hasMessageContaining("本月成绩未发布");
    assertThat(status(first)).isEqualTo("DRAFT");assertThat(status(second)).isEqualTo("DRAFT");
    assertThat(db.queryForObject("select count(*) from monthly_performance_group where talent_batch_id=?",Integer.class,batch)).isZero();
  }

  @Test void scoreOnlyNeedsAReasonAndLeavesGradesForLater(){
    long first=person("01"),second=person("02");
    review(first,"90");review(second,"80");
    draft(first);draft(second);

    assertThatThrownBy(()->controller.publishBatch("MONTH",month,null,batch,null,null,null,true,null))
      .isInstanceOf(BusinessException.class).hasMessageContaining("必须填写原因");
    Map<String,Object> result=controller.publishBatch("MONTH",month,null,batch,null,null,null,true,"工资单当日必须出成绩").data();

    assertThat(result).containsEntry("published",2);
    assertThat(status(first)).isEqualTo("PUBLISHED");
    assertThat(db.queryForObject("select count(*) from monthly_performance_group where talent_batch_id=?",Integer.class,batch)).isZero();
    assertThat(db.queryForObject("select count(*) from operation_log where action='PUBLISH_SCORE_WITHOUT_GRADE' and target_id=?",Integer.class,batch)).isEqualTo(1);
  }

  @Test void publishesEveryDraftInCurrentFilter(){
    long first=person("01"),second=person("02");
    review(first);review(second);
    draft(first);draft(second);

    Map<String,Object> result=controller.publishBatch("MONTH",month,null,batch,null,null,null,null,null).data();

    assertThat(result).containsEntry("published",2).containsEntry("skipped",0).containsEntry("notStarted",0);
    assertThat(status(first)).isEqualTo("PUBLISHED");
    assertThat(status(second)).isEqualTo("PUBLISHED");
  }

  @Test void oneMissingItemBlocksWholeBatchAndListsThePerson(){
    long ready=person("01"),missing=person("02");
    review(ready);draft(ready);draft(missing);

    assertThatThrownBy(()->controller.publishBatch("MONTH",month,null,batch,null,null,null,null,null))
      .isInstanceOf(BusinessException.class)
      .hasMessageContaining("整批未发布")
      .hasMessageContaining(tag+"-姓名02")
      .hasMessageContaining(tag+"-02")
      .hasMessageContaining("存在缺失评分，必须填写豁免原因和人工核定总分");
    // 原子性：排在前面的可发布草稿也必须留在 DRAFT（逐条提交的实现会把它留在 PUBLISHED）。
    assertThat(status(ready)).isEqualTo("DRAFT");
    assertThat(status(missing)).isEqualTo("DRAFT");
    assertThat(db.queryForObject("select count(*) from score_summary where employee_id in (?,?) and status='PUBLISHED'",Integer.class,ready,missing)).isZero();
  }

  @Test void alreadyPublishedRowsAreSkippedInsteadOfFailing(){
    long published=person("01"),pending=person("02");
    review(published);review(pending);
    controller.publish(draft(published),new EvaluationController.PublishRequest(null,null));
    draft(pending);

    Map<String,Object> result=controller.publishBatch("MONTH",month,null,batch,null,null,null,null,null).data();

    assertThat(result).containsEntry("published",1).containsEntry("skipped",1);
    assertThat(status(published)).isEqualTo("PUBLISHED");
    assertThat(status(pending)).isEqualTo("PUBLISHED");
  }
}
