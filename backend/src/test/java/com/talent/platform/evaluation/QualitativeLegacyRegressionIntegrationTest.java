package com.talent.platform.evaluation;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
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

/**
 * M1 硬性回归（真实链路 + 真实迁移）：V78/V79 迁移之后，未启用定性评价的旧方案在同一个周期、同一名员工上，
 * 最终分、缺项与维度快照必须与改造前完全一致；同时校验迁移给旧方案/旧汇总补的都是默认值。
 * 需要独立 MySQL 库：设置 QUALITATIVE_TEST_DB_URL 后运行（上下文启动时 Flyway 会真实执行 V78/V79）。
 */
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.MOCK)
@EnabledIfEnvironmentVariable(named="QUALITATIVE_TEST_DB_URL",matches=".+")
class QualitativeLegacyRegressionIntegrationTest {
  @DynamicPropertySource static void database(DynamicPropertyRegistry p){
    p.add("spring.datasource.url",()->System.getenv("QUALITATIVE_TEST_DB_URL"));
    p.add("app.bootstrap.demo-users-enabled",()->false);
  }

  @Autowired JdbcTemplate db;
  @Autowired EvaluationService evaluation;
  @Autowired PermissionService permissions;
  @Autowired ObjectMapper json;

  String tag;
  long admin,skillMentor,techManager,batch,employee,monthScheme,quarterScheme;
  final YearMonth month=YearMonth.of(2027,11);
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

  @BeforeEach void fixture(){
    tag="qm1-"+UUID.randomUUID().toString().substring(0,8);
    admin=user("-a","ADMIN");
    skillMentor=user("-s","MENTOR");
    techManager=user("-t","MENTOR");
    login(admin);
    db.update("insert into talent_batch(name) values(?)",tag);batch=last();
    db.update("insert into employee(employee_no,name,batch_id,status,mentor_user_id,skill_mentor_user_id) values(?,?,?,'ACTIVE',?,?)",tag+"-01",tag+"-01",batch,techManager,skillMentor);
    employee=last();
  }

  @AfterEach void clear(){SecurityContextHolder.clearContext();RequestContextHolder.resetRequestAttributes();}

  /** 改造前的八维方案：只写八维列，定性评价列由 V79 迁移补默认值。 */
  private void legacyMonthlyScheme(){
    db.update("""
      insert into score_scheme(batch_id,period_type,dimension_version,version,status,effective_month,exam_enabled,exam_weight,task_enabled,task_weight,mentor_enabled,mentor_weight,mentor_max_score,station_enabled,station_weight,training_enabled,training_weight,skill_mentor_enabled,skill_mentor_weight,skill_mentor_max_score,tech_manager_enabled,tech_manager_weight,tech_manager_max_score,defense_enabled,defense_weight,defense_max_score,defense_scope,bonus_cap,deduction_cap,created_by)
      values(?,'MONTH',2,1,'PUBLISHED',?,false,0,false,0,false,0,100,false,0,false,0,true,50,100,true,50,100,false,0,100,'MONTH',10,10,?)
      """,batch,month.atDay(1),admin);
    monthScheme=last();
  }

  private void legacyQuarterScheme(){
    db.update("""
      insert into score_scheme(batch_id,period_type,dimension_version,version,status,effective_month,effective_quarter,exam_enabled,exam_weight,task_enabled,task_weight,mentor_enabled,mentor_weight,mentor_max_score,station_enabled,station_weight,training_enabled,training_weight,skill_mentor_enabled,skill_mentor_weight,skill_mentor_max_score,tech_manager_enabled,tech_manager_weight,tech_manager_max_score,defense_enabled,defense_weight,defense_max_score,defense_scope,quarter_bonus_cap,quarter_deduction_cap,bonus_cap,deduction_cap,created_by)
      values(?,'QUARTER',2,1,'PUBLISHED',?,?,false,0,false,0,false,0,100,false,0,false,0,true,40,100,true,60,100,false,0,100,'QUARTER',5,5,10,10,?)
      """,batch,YearMonth.of(2027,10).atDay(1),quarterKey,admin);
    quarterScheme=last();
  }

  @Test void legacyMonthlySchemeKeepsTheEightDimensionScore(){
    legacyMonthlyScheme();
    // 迁移给旧方案补的都是默认值：未启用定性评价、权重 0、满分 100、k=1.00、无整场截止时刻。
    Map<String,Object> scheme=db.queryForMap("select qualitative_enabled,qualitative_weight,qualitative_max_score,qualitative_adjust_k,due_at from score_scheme where id=?",monthScheme);
    assertThat(String.valueOf(scheme.get("qualitative_enabled"))).isIn("false","0");
    assertThat((BigDecimal)scheme.get("qualitative_weight")).isEqualByComparingTo("0");
    assertThat((BigDecimal)scheme.get("qualitative_max_score")).isEqualByComparingTo("100");
    assertThat((BigDecimal)scheme.get("qualitative_adjust_k")).isEqualByComparingTo("1.00");
    // 历史方案不回填整场截止时刻：due_at 为空，任务截止时间继续按本周期最后一天兜底。
    assertThat(scheme.get("due_at")).isNull();

    db.update("insert into monthly_evaluation(employee_id,period_month,evaluator_type,evaluator_user_id,score,comment) values(?,?,'SKILL_MENTOR',?,80,'技能导师评分')",employee,month.atDay(1),skillMentor);
    db.update("insert into monthly_evaluation(employee_id,period_month,evaluator_type,evaluator_user_id,score,comment) values(?,?,'TECH_MANAGER',?,90,'技管老师评分')",employee,month.atDay(1),techManager);

    Map<String,Object> detail=evaluation.monthlyDetail(employee,month);
    // 改造前口径：50%×80 + 50%×90 = 85.00，且没有第九维。
    assertThat(detail.get("finalScore")).isEqualTo(new BigDecimal("85.00"));
    assertThat((List<?>)detail.get("missingItems")).isEmpty();
    assertThat(componentCodes(detail)).containsExactlyElementsOf(EvaluationService.BASE_COMPONENTS);

    long summary=evaluation.generateMonth(employee,month,evaluation.schemeFor(employee,month),null);
    Map<String,Object> row=db.queryForMap("select final_score,qualitative_score,component_snapshot from score_summary where id=?",summary);
    assertThat((BigDecimal)row.get("final_score")).isEqualByComparingTo("85.00");
    assertThat(row.get("qualitative_score")).isNull();
    String snapshot=String.valueOf(row.get("component_snapshot"));
    assertThat(snapshot).doesNotContain("QUALITATIVE");
    assertThat(snapshotCodes(snapshot)).containsExactlyElementsOf(EvaluationService.BASE_COMPONENTS);

    // 刷新草稿（等同迁移后重算）分数不变。
    evaluation.refreshDraft(summary);
    assertThat(db.queryForObject("select final_score from score_summary where id=?",BigDecimal.class,summary)).isEqualByComparingTo("85.00");
  }

  @Test void legacyQuarterSchemeKeepsTheEightDimensionScore(){
    legacyQuarterScheme();
    db.update("insert into quarter_evaluation(employee_id,period_key,evaluator_type,evaluator_user_id,scope_id,score,comment) values(?,?,'SKILL_MENTOR',?,0,70,'季度技能导师评分')",employee,quarterKey,skillMentor);
    db.update("insert into quarter_evaluation(employee_id,period_key,evaluator_type,evaluator_user_id,scope_id,score,comment) values(?,?,'TECH_MANAGER',?,0,80,'季度技管老师评分')",employee,quarterKey,techManager);

    Map<String,Object> detail=evaluation.quarterDetail(employee,quarterKey);
    // 改造前口径：40%×70 + 60%×80 = 76.00，季度链路同样没有第九维。
    assertThat(detail.get("finalScore")).isEqualTo(new BigDecimal("76.00"));
    assertThat((List<?>)detail.get("missingItems")).isEmpty();
    assertThat(componentCodes(detail)).containsExactlyElementsOf(EvaluationService.BASE_COMPONENTS);

    long summary=evaluation.writeQuarter(employee,quarterKey,evaluation.schemeById(quarterScheme),null);
    Map<String,Object> row=db.queryForMap("select final_score,qualitative_score,quarter_snapshot from score_summary where id=?",summary);
    assertThat((BigDecimal)row.get("final_score")).isEqualByComparingTo("76.00");
    assertThat(row.get("qualitative_score")).isNull();
    String snapshot=String.valueOf(row.get("quarter_snapshot"));
    assertThat(snapshot).doesNotContain("QUALITATIVE");
    assertThat(snapshotCodes(snapshot)).containsExactlyElementsOf(EvaluationService.BASE_COMPONENTS);

    evaluation.refreshQuarterDraft(summary);
    assertThat(db.queryForObject("select final_score from score_summary where id=?",BigDecimal.class,summary)).isEqualByComparingTo("76.00");
  }

  @SuppressWarnings("unchecked")
  private List<String> componentCodes(Map<String,Object> detail){
    List<Map<String,Object>> components=(List<Map<String,Object>>)detail.get("components");
    return components.stream().map(x->String.valueOf(x.get("code"))).toList();
  }

  private List<String> snapshotCodes(String snapshot){
    try{
      JsonNode node=json.readTree(snapshot).get("components");
      return java.util.stream.StreamSupport.stream(node.spliterator(),false).map(x->x.get("code").asText()).toList();
    }catch(Exception error){throw new IllegalStateException(error);}
  }
}
