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
 * 模板与评价方案职责拆分（真实库 + 真实迁移）：
 * 模板只决定「启用哪些维度 + 维度权重 + 四维子权重 + 周期类型 + 名称」，
 * 考试场次 / 任务成果 / 定性设置 / 加减分上限 / 板块 / 整场截止时间都在「生成方案」这一步按本场配置。
 * 需要独立 MySQL 库：设置 ADJUSTMENT_TEST_DB_URL 后运行。
 */
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.MOCK)
@EnabledIfEnvironmentVariable(named="ADJUSTMENT_TEST_DB_URL",matches=".+")
class SchemeGenerationIntegrationTest {
  @DynamicPropertySource static void database(DynamicPropertyRegistry p){
    p.add("spring.datasource.url",()->System.getenv("ADJUSTMENT_TEST_DB_URL"));
    p.add("app.bootstrap.demo-users-enabled",()->false);
  }

  @Autowired JdbcTemplate db;
  @Autowired EvaluationService evaluation;
  @Autowired EvaluationController controller;
  @Autowired PermissionService permissions;

  String tag;
  long admin,batch,railUnit,locomotiveUnit,employee,paper,examA,examB;
  final YearMonth month=YearMonth.of(2027,8);

  void login(long id){
    RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(new MockHttpServletRequest()));
    SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(permissions.load(id),null,List.of()));
  }

  long last(){return db.queryForObject("select last_insert_id()",Long.class);}

  @BeforeEach void fixture(){
    tag="sgn-"+UUID.randomUUID().toString().substring(0,8);
    db.update("insert into sys_user(username,display_name,password_hash,role,must_change_password) values(?,?,'unused','ADMIN',false)",tag+"-a",tag+"-a");
    admin=last();
    db.update("insert into sys_user_role(user_id,role_code,is_primary,assigned_by) values(?,?,true,?)",admin,"ADMIN",admin);
    login(admin);
    db.update("insert into talent_batch(name) values(?)",tag);batch=last();
    db.update("insert into business_unit(name,enabled) values(?,true)",tag+"-城轨");railUnit=last();
    db.update("insert into business_unit(name,enabled) values(?,true)",tag+"-机车");locomotiveUnit=last();
    db.update("insert into employee(employee_no,name,batch_id,business_unit_id,status) values(?,?,?,?,'ACTIVE')",tag+"-01",tag+"-01",batch,railUnit);
    employee=last();
    db.update("insert into exam_paper(name,created_by) values(?,?)",tag,admin);paper=last();
    db.update("insert into exam_question_bank(name,enabled,created_by) values(?,true,?)",tag+"-题库",admin);long bank=last();
    db.update("insert into question_bank(bank_id,question_type,stem,default_score,created_by) values(?,'SINGLE','题目',100,?)",bank,admin);long question=last();
    db.update("insert into exam_paper_question(paper_id,question_id,score,sort_order) values(?,?,100,1)",paper,question);
    examA=exam(tag+"-考试A");examB=exam(tag+"-考试B");
  }

  @AfterEach void clear(){SecurityContextHolder.clearContext();RequestContextHolder.resetRequestAttributes();}

  private long exam(String name){
    db.update("insert into exam_plan(paper_id,name,starts_at,ends_at,duration_minutes,score_month,status,created_by) values(?,?,'2026-01-01 09:00:00','2026-01-02 09:00:00',60,?, 'PUBLISHED',?)",paper,name,month.atDay(1),admin);
    return last();
  }

  /** 模板只写「维度开关 + 权重 + 周期类型 + 名称」；dimension_version=2 表示八维口径。 */
  private long template(String suffix,boolean examOn,boolean taskOn,boolean qualitativeOn){
    db.update("""
      insert into evaluation_template(name,period_type,status,dimension_version,exam_enabled,exam_weight,exam_max_score,task_enabled,task_weight,task_max_score,station_enabled,station_weight,station_max_score,skill_mentor_enabled,skill_mentor_weight,skill_mentor_max_score,tech_manager_enabled,tech_manager_weight,tech_manager_max_score,area_manager_enabled,area_manager_weight,area_manager_max_score,class_teacher_enabled,class_teacher_weight,class_teacher_max_score,qualitative_enabled,qualitative_weight,qualitative_max_score,qualitative_adjust_k,bonus_cap,deduction_cap,quarter_bonus_cap,quarter_deduction_cap,created_by,updated_by)
      values(?, 'MONTH','ACTIVE',2,?,?,100,?,?,100,false,0,100,false,0,100,false,0,100,false,0,100,false,0,100,?,?,100,1.00,10,10,10,10,?,?)
      """,tag+"-"+suffix,examOn,examOn?new BigDecimal("40"):BigDecimal.ZERO,taskOn,taskOn?new BigDecimal("40"):BigDecimal.ZERO,qualitativeOn,qualitativeOn?new BigDecimal("20"):BigDecimal.ZERO,admin,admin);
    return last();
  }

  /** 模板表里的历史考试/任务明细行：保留在库里但已不再参与生成方案，用来验证不会被拷贝。 */
  private void templateExam(long templateId,long examId,String weight){
    db.update("insert into evaluation_template_source_weight(template_id,component_type,source_kind,source_id,weight) values(?,'EXAM','PLAN',?,?)",templateId,examId,new BigDecimal(weight));
  }

  private void templateQualitative(long templateId,List<String> roleCodes){
    int order=0;
    for(String code:List.of("PROFESSIONAL","SITE_SERVICE","INNOVATION","HSE"))
      db.update("insert into evaluation_template_qualitative_dimension(template_id,dimension_code,label,weight,sort_order) values(?,?,?,25,?)",templateId,code,code,order++);
    order=0;
    for(String code:roleCodes)
      db.update("insert into evaluation_template_qualitative_role(template_id,role_code,tag_enabled,sort_order) values(?,?,true,?)",templateId,code,order++);
  }

  private EvaluationController.ApplyTemplateRequest request(long templateId,Long unitId,String name,Boolean publish,
      List<EvaluationController.SourceWeightRequest> exams,List<EvaluationController.SourceWeightRequest> tasks,
      List<EvaluationController.QualitativeDimensionRequest> dimensions,List<EvaluationController.QualitativeRoleRequest> roles,
      BigDecimal adjustK){
    return new EvaluationController.ApplyTemplateRequest(templateId,batch,month,null,publish,null,unitId,name,
      exams,tasks,null,null,null,null,dimensions,roles,adjustK);
  }

  private List<EvaluationController.SourceWeightRequest> examWeight(long examId,String weight){
    return List.of(new EvaluationController.SourceWeightRequest(examId,"PLAN:"+examId,new BigDecimal(weight)));
  }

  private String missingItems(){
    return db.queryForObject("select missing_items from score_summary where employee_id=? and summary_type='MONTH' and period_key=?",String.class,employee,month.toString());
  }

  /** (a) 没勾考试/任务：生成方案不要求配置，落库后也不产生 EXAM/TASK 缺项。 */
  @Test void uncheckedDimensionsNeedNoConfigAndProduceNoMissingItems(){
    long tpl=template("不勾考试任务",false,false,false);
    long schemeId=controller.applyTemplate(request(tpl,railUnit,"2026届新员工城轨板块2027年8月评价方案",true,List.of(),List.of(),null,null,null)).data();

    assertThat(db.queryForObject("select name from score_scheme where id=?",String.class,schemeId)).isEqualTo("2026届新员工城轨板块2027年8月评价方案");
    assertThat(db.queryForObject("select exam_enabled from score_scheme where id=?",Boolean.class,schemeId)).isFalse();
    assertThat(db.queryForObject("select task_enabled from score_scheme where id=?",Boolean.class,schemeId)).isFalse();
    assertThat(db.queryForObject("select count(*) from score_scheme_source_weight where scheme_id=?",Integer.class,schemeId)).isZero();

    evaluation.generateMonth(employee,month,evaluation.schemeFor(employee,month),null);
    String missing=missingItems();
    assertThat(missing==null?"":missing).doesNotContain("EXAM").doesNotContain("TASK");
  }

  /** (b) 勾了考试/定性却提交空配置：拒绝生成并给出中文提示；未勾选的维度不参与校验。 */
  @Test void emptyConfigForEnabledDimensionIsRejected(){
    long examOnly=template("只勾考试",true,false,false);
    assertThatThrownBy(()->controller.applyTemplate(request(examOnly,railUnit,"空考试配置",false,List.of(),List.of(),null,null,null)))
      .isInstanceOf(BusinessException.class).hasMessageContaining("请选择参与的考试场次");

    long qualitativeOnly=template("只勾定性",false,false,true);
    assertThatThrownBy(()->controller.applyTemplate(request(qualitativeOnly,railUnit,"空定性配置",false,List.of(),List.of(),List.of(),List.of(),null)))
      .isInstanceOf(BusinessException.class).hasMessageContaining("请填写四维子权重");

    // 同一模板只配置了考试：任务维度未启用，不需要任务成果配置。
    long schemeId=controller.applyTemplate(request(examOnly,railUnit,"只配考试",false,examWeight(examA,"100"),List.of(),null,null,null)).data();
    assertThat(db.queryForObject("select count(*) from score_scheme_source_weight where scheme_id=? and component_type='EXAM'",Integer.class,schemeId)).isEqualTo(1);
    assertThat(db.queryForObject("select count(*) from score_scheme_source_weight where scheme_id=? and component_type='TASK'",Integer.class,schemeId)).isZero();
  }

  /** (c) 方案名落库；同名允许，但同一批次 + 同期间 + 同板块仍只能生成一次。 */
  @Test void schemeNameIsStoredAndDuplicateNameAllowedAcrossUnits(){
    long tpl=template("命名",false,false,false);
    long rail=controller.applyTemplate(request(tpl,railUnit,"2026届新员工评价方案",false,List.of(),List.of(),null,null,null)).data();
    long locomotive=controller.applyTemplate(request(tpl,locomotiveUnit,"2026届新员工评价方案",false,List.of(),List.of(),null,null,null)).data();

    assertThat(db.queryForList("select id,name,business_unit_id from score_scheme where id in (?,?)",rail,locomotive))
      .allSatisfy(row->assertThat(row.get("name")).isEqualTo("2026届新员工评价方案"));
    assertThatThrownBy(()->controller.applyTemplate(request(tpl,railUnit,"重复生成",false,List.of(),List.of(),null,null,null)))
      .isInstanceOf(BusinessException.class).hasMessageContaining("已经应用过方案");

    long unnamed=controller.applyTemplate(new EvaluationController.ApplyTemplateRequest(tpl,batch,month,null,false,null,null))
      .data();
    assertThat(db.queryForObject("select name from score_scheme where id=?",String.class,unnamed)).isNull();
  }

  /** (d) 模板上的历史考试/任务行不再被任何生成路径拷贝：只认本场配置；改造前的老方案快照保持完整可用。 */
  @Test void templateRowsAreNeverCopiedIntoNewSchemesAndOldSnapshotStaysIntact(){
    long legacyScheme=oldScheme();
    long tpl=template("老模板不再预填",true,false,false);
    templateExam(tpl,examA,"100");

    long schemeId=controller.applyTemplate(request(tpl,railUnit,"本场选考试",false,examWeight(examB,"100"),List.of(),null,null,null)).data();
    var rows=db.queryForList("select component_type,source_kind,source_id from score_scheme_source_weight where scheme_id=?",schemeId);
    assertThat(rows).hasSize(1);
    assertThat(rows.get(0).get("component_type")).isEqualTo("EXAM");
    assertThat(((Number)rows.get(0).get("source_id")).longValue()).isEqualTo(examB);

    // 老调用方不传本场配置时不再从模板拷贝明细：方案里没有任何考试场次，也不会拿模板里的旧行凑数。
    long implicit=controller.applyTemplate(new EvaluationController.ApplyTemplateRequest(tpl,batch,month,null,false,null,locomotiveUnit)).data();
    assertThat(db.queryForObject("select count(*) from score_scheme_source_weight where scheme_id=?",Integer.class,implicit)).isZero();

    // 改造前生成的老方案（配置写在自己身上）快照与明细都不受影响。
    assertThat(db.queryForObject("select name from score_scheme where id=?",String.class,legacyScheme)).isNull();
    assertThat(db.queryForObject("select count(*) from score_scheme_source_weight where scheme_id=?",Integer.class,legacyScheme)).isEqualTo(1);
  }

  /** (e) 一切都按本场配置落库：考试场次、定性四维/角色/k、加减分上限；模板上的旧行不参与。 */
  @Test void explicitConfigDecidesEverything(){
    long tpl=template("本场覆盖",true,false,true);
    templateExam(tpl,examA,"100");
    templateQualitative(tpl,List.of("STATION_MANAGER"));
    var dimensions=List.of(
      new EvaluationController.QualitativeDimensionRequest("PROFESSIONAL",null,new BigDecimal("40")),
      new EvaluationController.QualitativeDimensionRequest("SITE_SERVICE",null,new BigDecimal("20")),
      new EvaluationController.QualitativeDimensionRequest("INNOVATION",null,new BigDecimal("20")),
      new EvaluationController.QualitativeDimensionRequest("HSE",null,new BigDecimal("20")));
    var request=new EvaluationController.ApplyTemplateRequest(tpl,batch,month,null,false,null,railUnit,"本场方案",
      examWeight(examB,"100"),List.of(),new BigDecimal("6"),new BigDecimal("4"),null,null,
      dimensions,List.of(new EvaluationController.QualitativeRoleRequest("SKILL_MENTOR",false)),new BigDecimal("0.50"));
    long schemeId=controller.applyTemplate(request).data();

    var exams=db.queryForList("select source_kind,source_id,weight from score_scheme_source_weight where scheme_id=? and component_type='EXAM'",schemeId);
    assertThat(exams).hasSize(1);
    assertThat(((Number)exams.get(0).get("source_id")).longValue()).isEqualTo(examB);
    assertThat(new BigDecimal(String.valueOf(exams.get(0).get("weight")))).isEqualByComparingTo("100");

    assertThat(db.queryForObject("select weight from score_scheme_qualitative_dimension where scheme_id=? and dimension_code='PROFESSIONAL'",BigDecimal.class,schemeId))
      .isEqualByComparingTo("40");
    assertThat(db.queryForList("select role_code from score_scheme_qualitative_role where scheme_id=?",String.class,schemeId))
      .containsExactly("SKILL_MENTOR");
    assertThat(db.queryForObject("select qualitative_adjust_k from score_scheme where id=?",BigDecimal.class,schemeId))
      .isEqualByComparingTo("0.50");
    Map<String,Object> caps=db.queryForMap("select bonus_cap,deduction_cap from score_scheme where id=?",schemeId);
    assertThat(new BigDecimal(String.valueOf(caps.get("bonus_cap")))).isEqualByComparingTo("6");
    assertThat(new BigDecimal(String.valueOf(caps.get("deduction_cap")))).isEqualByComparingTo("4");
  }

  /** 改造前生成的老方案（name 为空、配置写在方案自己身上）。 */
  private long oldScheme(){
    db.update("""
      insert into score_scheme(batch_id,period_type,dimension_version,version,status,effective_month,exam_enabled,exam_weight,task_enabled,task_weight,mentor_enabled,mentor_weight,mentor_max_score,station_enabled,station_weight,training_enabled,training_weight,skill_mentor_enabled,skill_mentor_weight,skill_mentor_max_score,tech_manager_enabled,tech_manager_weight,tech_manager_max_score,defense_enabled,defense_weight,defense_max_score,defense_scope,bonus_cap,deduction_cap,qualitative_enabled,qualitative_weight,qualitative_max_score,qualitative_adjust_k,created_by)
      values(?,'MONTH',2,1,'DRAFT',?,true,100,false,0,false,0,100,false,0,false,0,false,0,100,false,0,100,false,0,100,'MONTH',10,10,false,0,100,1.00,?)
      """,batch,month.minusMonths(1).atDay(1),admin);
    long scheme=last();
    db.update("insert into score_scheme_source_weight(scheme_id,component_type,source_kind,source_id,weight) values(?,'EXAM','PLAN',?,100)",scheme,examA);
    return scheme;
  }
}
