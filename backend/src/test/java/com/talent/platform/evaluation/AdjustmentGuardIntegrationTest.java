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
 * 加减分三个口径的回归（真实库 + 真实迁移）：
 * ① 月度明细发布后读快照，不再实时累加加减分；
 * ② 手工登记写入前校验单类上限与本期上限，超限拒绝并留审计，读分仍保留截断兜底；
 * ③ 已发布周期禁止再登记加减分，提示走「修订与重开」。
 * 需要独立 MySQL 库：设置 QUALITATIVE_TEST_DB_URL 后运行。
 */
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.MOCK)
@EnabledIfEnvironmentVariable(named="QUALITATIVE_TEST_DB_URL",matches=".+")
class AdjustmentGuardIntegrationTest {
  @DynamicPropertySource static void database(DynamicPropertyRegistry p){
    p.add("spring.datasource.url",()->System.getenv("QUALITATIVE_TEST_DB_URL"));
    p.add("app.bootstrap.demo-users-enabled",()->false);
  }

  @Autowired JdbcTemplate db;
  @Autowired EvaluationService evaluation;
  @Autowired EvaluationController controller;
  @Autowired PermissionService permissions;

  String tag;
  long admin,batch,unit,employee,category;
  final YearMonth month=YearMonth.of(2027,7);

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

  @BeforeEach void fixture(){
    tag="adj-"+UUID.randomUUID().toString().substring(0,8);
    admin=user("-a","ADMIN");
    login(admin);
    db.update("insert into talent_batch(name) values(?)",tag);batch=last();
    db.update("insert into business_unit(name,enabled) values(?,true)",tag+"-板块");unit=last();
    db.update("insert into employee(employee_no,name,batch_id,business_unit_id,status) values(?,?,?,?,'ACTIVE')",tag+"-01",tag+"-01",batch,unit);
    employee=last();
    // 只有定性评价的方案：定性原始分 80 → 综合分 80，加班分/扣分上限各 10，便于逐位核对。
    db.update("""
      insert into score_scheme(batch_id,period_type,dimension_version,version,status,effective_month,exam_enabled,exam_weight,task_enabled,task_weight,mentor_enabled,mentor_weight,mentor_max_score,station_enabled,station_weight,training_enabled,training_weight,skill_mentor_enabled,skill_mentor_weight,skill_mentor_max_score,tech_manager_enabled,tech_manager_weight,tech_manager_max_score,defense_enabled,defense_weight,defense_max_score,defense_scope,bonus_cap,deduction_cap,qualitative_enabled,qualitative_weight,qualitative_max_score,qualitative_adjust_k,created_by)
      values(?,'MONTH',2,1,'PUBLISHED',?,false,0,false,0,false,0,100,false,0,false,0,false,0,100,false,0,100,false,0,100,'MONTH',10,10,true,100,100,1.00,?)
      """,batch,month.atDay(1),admin);
    long task=task();
    db.update("insert into evaluation_rating_reviewer(task_id,reviewer_user_id,status,assigned_by) values(?,?,'ACTIVE',?)",task,admin,admin);
    db.update("insert into qualitative_review(task_type,task_id,reviewer_user_id,total_score,revision) values('MONTH',?,?,'80.00',1)",task,admin);
    db.update("insert into evaluation_adjustment_category(adjust_type,name,max_points,enabled,sort_order,created_by,updated_by) values('BONUS',?,5,true,1,?,?)",tag+"-专项贡献",admin,admin);
    category=last();
    evaluation.generateMonth(employee,month,evaluation.schemeFor(employee,month),null);
  }

  @AfterEach void clear(){SecurityContextHolder.clearContext();RequestContextHolder.resetRequestAttributes();}

  private long task(){
    db.update("insert into evaluation_rating_task(employee_id,period_month,component_type,scope_id,status,created_by,updated_by) values(?,?,'QUALITATIVE',0,'ACTIVE',?,?)",employee,month.atDay(1),admin,admin);
    return last();
  }

  private long draftSummary(){return db.queryForObject("select id from score_summary where employee_id=? and summary_type='MONTH' and period_key=? and status='DRAFT'",Long.class,employee,month.toString());}

  private EvaluationController.AdjustmentRequest request(String type,String points,Long categoryId){
    return new EvaluationController.AdjustmentRequest(employee,month,type,new BigDecimal(points),"阶段冲刺",null,categoryId);
  }

  // ---------------------------------------------------------------- ② 写入校验

  @Test void manualAdjustmentValidatesCategoryAndPeriodCap(){
    login(admin);
    long first=controller.adjustment(request("BONUS","6",null)).data();
    assertThat(first).isPositive();
    // 本期加分合计 6+5=11 > 上限 10：直接拒绝并给出中文提示（改回去会静默写入成功）。
    assertThatThrownBy(()->controller.adjustment(request("BONUS","5",null)))
      .isInstanceOf(BusinessException.class)
      .hasMessageContaining("本期加分合计不能超过上限 10 分（已登记 6 分，本次 5 分）");
    // 单类上限：类别「专项贡献」单项 5 分，本次 6 分直接拒绝。
    assertThatThrownBy(()->controller.adjustment(request("BONUS","6",category)))
      .isInstanceOf(BusinessException.class)
      .hasMessageContaining("单项上限 5 分");
    // 扣分侧同口径：9.5 可写，再加 1 就超额。
    controller.adjustment(request("DEDUCTION","9.5",null));
    assertThatThrownBy(()->controller.adjustment(request("DEDUCTION","1",null)))
      .isInstanceOf(BusinessException.class)
      .hasMessageContaining("本期扣分合计不能超过上限 10 分（已登记 9.5 分，本次 1 分）");
    // 写入成功仍留审计，且审计里带写入前的已登记合计。
    String detail=db.queryForObject("select after_value from operation_log where action='CREATE_SCORE_ADJUSTMENT' order by id desc limit 1",String.class);
    assertThat(detail).contains("registeredBefore");
  }

  @Test void readTimeStillTruncatesAtCapWhenDataWasWrittenOutsideTheEndpoint(){
    login(admin);
    // 绕过接口直接写 20 分（模拟历史脏数据/直接改库），读分时必须按上限 10 截断。
    db.update("insert into score_adjustment(employee_id,period_month,period_type,period_key,adjustment_type,points,reason,created_by,source) values(?,?,'MONTH',?,'BONUS',20,'历史脏数据',?,'MANUAL')",employee,month.atDay(1),month.toString(),admin);
    var detail=controller.monthlyDetail(employee,month).data();
    assertThat(decimal(detail.get("bonus"))).isEqualByComparingTo("10");
    assertThat(decimal(detail.get("finalScore"))).isEqualByComparingTo("90");
  }

  // ---------------------------------------------------------------- ③ 已发布拦截

  @Test void publishedPeriodRejectsNewAdjustmentsWithReopenHint(){
    login(admin);
    controller.adjustment(request("BONUS","6",null));
    controller.publish(draftSummary(),new EvaluationController.PublishRequest(null,null));
    assertThatThrownBy(()->controller.adjustment(request("BONUS","1",null)))
      .isInstanceOf(BusinessException.class)
      .hasMessageContaining("无法再登记加减分").hasMessageContaining("「修订与重开」");
    assertThat(db.queryForObject("select count(*) from score_adjustment where employee_id=? and reason='阶段冲刺'",Integer.class,employee)).isEqualTo(1);
  }

  // ---------------------------------------------------------------- ① 明细口径

  @Test void monthlyDetailReadsSnapshotAfterPublishAndStaysLiveForDrafts(){
    login(admin);
    controller.adjustment(request("BONUS","6",null));
    var draftView=controller.monthlyDetail(employee,month).data();
    assertThat(draftView.get("scoreSource")).isEqualTo("LIVE");
    assertThat(decimal(draftView.get("finalScore"))).isEqualByComparingTo("86");

    long summary=draftSummary();
    controller.publish(summary,new EvaluationController.PublishRequest(null,null));
    // 发布后绕过接口补 20 分：明细必须保持发布时的加分与综合分，不能跟着实时变。
    db.update("insert into score_adjustment(employee_id,period_month,period_type,period_key,adjustment_type,points,reason,created_by,source) values(?,?,'MONTH',?,'BONUS',20,'发布后补录',?,'MANUAL')",employee,month.atDay(1),month.toString(),admin);
    var publishedView=controller.monthlyDetail(employee,month).data();
    assertThat(publishedView.get("scoreSource")).isEqualTo("SNAPSHOT");
    assertThat(publishedView.get("draftExists")).isEqualTo(false);
    assertThat(decimal(publishedView.get("bonus"))).isEqualByComparingTo("6");
    assertThat(decimal(publishedView.get("finalScore"))).isEqualByComparingTo("86");
    // 重开产生新草稿后仍是上次发布口径，并给出提示。
    long reopened=controller.reopen(summary,new EvaluationController.ReopenRequest("补录加分后重算")).data();
    controller.adjustment(request("DEDUCTION","1",null));
    assertThat(db.queryForObject("select status from score_summary where id=?",String.class,reopened)).isEqualTo("DRAFT");
    var reopenedView=controller.monthlyDetail(employee,month).data();
    assertThat(reopenedView.get("scoreSource")).isEqualTo("SNAPSHOT");
    assertThat(reopenedView.get("draftExists")).isEqualTo(true);
    assertThat(reopenedView.get("notice")).isEqualTo(EvaluationController.DRAFT_NOTICE);
    assertThat(decimal(reopenedView.get("finalScore"))).isEqualByComparingTo("86");
    // 草稿是实时口径：包含发布后绕过接口补录的 20 分，但读时仍按上限截断 → 80 + min(6+20,10) − 1 = 89。
    // 明细展示的 86 是上次发布口径，草稿口径要看汇总行；两者不一致正是「发布后不跟着变」的预期。
    BigDecimal draftFinal=db.queryForObject("select final_score from score_summary where id=?",BigDecimal.class,reopened);
    assertThat(draftFinal).isEqualByComparingTo("89");
  }

  private static BigDecimal decimal(Object value){return value==null?null:new BigDecimal(String.valueOf(value));}
}
