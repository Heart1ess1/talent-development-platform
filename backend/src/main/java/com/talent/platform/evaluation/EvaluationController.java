package com.talent.platform.evaluation;

import com.alibaba.excel.EasyExcel;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.talent.platform.common.*;
import com.talent.platform.security.*;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.YearMonth;
import java.util.*;

@RestController
@RequestMapping("/api/v1/evaluation")
public class EvaluationController {
  private final JdbcTemplate db;
  private final PermissionService permissions;
  private final AuditService audit;
  private final EvaluationService service;
  private final EvaluationAssignmentService assignments;
  private final ObjectMapper json;

  public EvaluationController(JdbcTemplate db, PermissionService permissions, AuditService audit, EvaluationService service, EvaluationAssignmentService assignments, ObjectMapper json) {
    this.db = db; this.permissions = permissions; this.audit = audit; this.service = service; this.assignments=assignments;this.json = json;
  }

  @org.springframework.beans.factory.annotation.Autowired private com.talent.platform.schedule.ScheduleService schedules;
  @org.springframework.beans.factory.annotation.Autowired private EvaluationRevisionService revisions;
  @org.springframework.beans.factory.annotation.Autowired private EvaluationAutomationService automation;
  @org.springframework.beans.factory.annotation.Autowired private EvaluationSchemeInvalidationService invalidation;
  @org.springframework.beans.factory.annotation.Autowired private MonthlyPerformanceService performance;
  @org.springframework.beans.factory.annotation.Autowired private QuarterlyPerformanceService quarterPerformance;
  @org.springframework.beans.factory.annotation.Autowired private QualitativeEvaluationService qualitative;
  @org.springframework.beans.factory.annotation.Autowired private PerformanceSettlementService settlement;
  @org.springframework.beans.factory.annotation.Autowired private EvaluationReviewerBackfillService backfill;
  public record TemplateRequest(
    @NotBlank @Size(max=128) String name, @Size(max=500) String description,
    boolean examEnabled, @NotNull @DecimalMin("0") @Digits(integer=5,fraction=2) BigDecimal examWeight, @NotNull @DecimalMin(value="0", inclusive=false) @Digits(integer=5,fraction=2) BigDecimal examMaxScore,
    boolean taskEnabled, @NotNull @DecimalMin("0") @Digits(integer=5,fraction=2) BigDecimal taskWeight, @NotNull @DecimalMin(value="0", inclusive=false) @Digits(integer=5,fraction=2) BigDecimal taskMaxScore,
    boolean stationEnabled, @NotNull @DecimalMin("0") @Digits(integer=5,fraction=2) BigDecimal stationWeight, @NotNull @DecimalMin(value="0", inclusive=false) @Digits(integer=5,fraction=2) BigDecimal stationMaxScore,
    @Pattern(regexp="AUTO_BY_DAYS|PRIMARY_STATION") String stationAggregationMode,
    boolean defenseEnabled, @DecimalMin("0") @Digits(integer=3,fraction=2) BigDecimal defenseWeight, @DecimalMin(value="0",inclusive=false) @Digits(integer=5,fraction=2) BigDecimal defenseMaxScore,
    BigDecimal quarterMonth1Weight,
    BigDecimal quarterMonth2Weight,
    BigDecimal quarterMonth3Weight,
    @NotNull @DecimalMin("0") @Digits(integer=5,fraction=2) BigDecimal bonusCap, @NotNull @DecimalMin("0") @Digits(integer=5,fraction=2) BigDecimal deductionCap,
    @Pattern(regexp="MONTH|QUARTER") String periodType,
    @DecimalMin("0") @Digits(integer=5,fraction=2) BigDecimal quarterBonusCap,@DecimalMin("0") @Digits(integer=5,fraction=2) BigDecimal quarterDeductionCap,
    Boolean skillMentorEnabled,@DecimalMin("0") @Digits(integer=5,fraction=2) BigDecimal skillMentorWeight,@DecimalMin("0") @Digits(integer=5,fraction=2) BigDecimal skillMentorMaxScore,
    Boolean techManagerEnabled,@DecimalMin("0") @Digits(integer=5,fraction=2) BigDecimal techManagerWeight,@DecimalMin("0") @Digits(integer=5,fraction=2) BigDecimal techManagerMaxScore,
    Boolean areaManagerEnabled,@DecimalMin("0") @Digits(integer=5,fraction=2) BigDecimal areaManagerWeight,@DecimalMin("0") @Digits(integer=5,fraction=2) BigDecimal areaManagerMaxScore,
    Boolean classTeacherEnabled,@DecimalMin("0") @Digits(integer=5,fraction=2) BigDecimal classTeacherWeight,@DecimalMin("0") @Digits(integer=5,fraction=2) BigDecimal classTeacherMaxScore,
    Boolean qualitativeEnabled,@DecimalMin("0") @Digits(integer=5,fraction=2) BigDecimal qualitativeWeight,@DecimalMin("0") @Digits(integer=5,fraction=2) BigDecimal qualitativeMaxScore,
    @Digits(integer=1,fraction=2) BigDecimal qualitativeAdjustK,
    List<@Valid QualitativeDimensionRequest> qualitativeDimensions,List<@Valid QualitativeRoleRequest> qualitativeRoles) { public TemplateRequest { quarterMonth1Weight=quarterMonth1Weight==null?new BigDecimal("33.33"):quarterMonth1Weight;quarterMonth2Weight=quarterMonth2Weight==null?new BigDecimal("33.33"):quarterMonth2Weight;quarterMonth3Weight=quarterMonth3Weight==null?new BigDecimal("33.34"):quarterMonth3Weight;periodType=periodType==null||periodType.isBlank()?"MONTH":periodType;quarterBonusCap=quarterBonusCap==null?bigDecimal("10"):quarterBonusCap;quarterDeductionCap=quarterDeductionCap==null?bigDecimal("10"):quarterDeductionCap;
      // 周期专属字段不跨周期落库：月度模板不写季度上限/季度月份权重，季度模板不写月度加扣分上限。
      if("QUARTER".equals(periodType)){bonusCap=BigDecimal.ZERO;deductionCap=BigDecimal.ZERO;}
      else{quarterBonusCap=BigDecimal.ZERO;quarterDeductionCap=BigDecimal.ZERO;quarterMonth1Weight=BigDecimal.ZERO;quarterMonth2Weight=BigDecimal.ZERO;quarterMonth3Weight=BigDecimal.ZERO;}
      skillMentorEnabled=Boolean.TRUE.equals(skillMentorEnabled);techManagerEnabled=Boolean.TRUE.equals(techManagerEnabled);areaManagerEnabled=Boolean.TRUE.equals(areaManagerEnabled);classTeacherEnabled=Boolean.TRUE.equals(classTeacherEnabled);
      skillMentorMaxScore=maxScore(skillMentorMaxScore);techManagerMaxScore=maxScore(techManagerMaxScore);areaManagerMaxScore=maxScore(areaManagerMaxScore);classTeacherMaxScore=maxScore(classTeacherMaxScore);
      skillMentorWeight=weightOf(skillMentorEnabled,skillMentorWeight);techManagerWeight=weightOf(techManagerEnabled,techManagerWeight);areaManagerWeight=weightOf(areaManagerEnabled,areaManagerWeight);classTeacherWeight=weightOf(classTeacherEnabled,classTeacherWeight);
      // 定性评价（第九维）：未勾选时权重强制归零、子配置一律留空，旧模板的落库结果与校验行为保持不变。
      qualitativeEnabled=Boolean.TRUE.equals(qualitativeEnabled);qualitativeMaxScore=maxScore(qualitativeMaxScore);
      qualitativeAdjustK=qualitativeAdjustK==null?new BigDecimal("1.00"):qualitativeAdjustK;qualitativeWeight=weightOf(qualitativeEnabled,qualitativeWeight);
      qualitativeDimensions=qualitativeEnabled&&qualitativeDimensions!=null?qualitativeDimensions:List.of();
      qualitativeRoles=qualitativeEnabled&&qualitativeRoles!=null?qualitativeRoles:List.of();
    } private static BigDecimal bigDecimal(String value){return new BigDecimal(value);} private static BigDecimal weightOf(boolean enabled,BigDecimal weight){return enabled?(weight==null?BigDecimal.ZERO:weight):BigDecimal.ZERO;} private static BigDecimal maxScore(BigDecimal value){return value==null?new BigDecimal("100"):value;} }
  /** 定性评价四维子权重（合计 100），label 仅用于展示，落库时为空则按维度编码取标准名。 */
  public record QualitativeDimensionRequest(@NotBlank String dimensionCode,@Size(max=64) String label,@DecimalMin("0") @Digits(integer=5,fraction=2) BigDecimal weight) {}
  /** 定性评价推送角色能力：tagEnabled=true 表示该角色既能打四维分也能打标签。 */
  public record QualitativeRoleRequest(@NotBlank String roleCode,Boolean tagEnabled) {}
  /** sourceCode 采用“来源:考试 id”（PLAN:16 / LEGACY:16）；旧客户端只传 sourceId 时按 exam_plan 处理。 */
  public record SourceWeightRequest(Long sourceId,String sourceCode,@NotNull @DecimalMin(value="0",inclusive=false) @Digits(integer=5,fraction=2) BigDecimal weight) {}
  /**
   * 生成方案：模板只提供「启用哪些维度 + 维度权重 + 四维子权重默认值 + 周期类型」，
   * 具体考试场次 / 任务成果 / 定性设置 / 加减分上限 / 板块 / 整场截止时刻都在这一步由本场配置。
   * 未传具体配置时回退到模板里的旧配置（老模板兼容），仍为空且维度已启用则拒绝。
   */
  public record ApplyTemplateRequest(@NotNull Long templateId, @NotNull Long batchId, @NotNull YearMonth effectiveMonth, @Pattern(regexp="[0-9]{4}-Q[1-4]") String effectiveQuarter, Boolean publish, java.time.LocalDateTime dueAt, Long businessUnitId,
    @Size(max=128) String name,
    List<@Valid SourceWeightRequest> examSourceWeights,List<@Valid SourceWeightRequest> taskSourceWeights,
    @DecimalMin("0") @Digits(integer=5,fraction=2) BigDecimal bonusCap,@DecimalMin("0") @Digits(integer=5,fraction=2) BigDecimal deductionCap,
    @DecimalMin("0") @Digits(integer=5,fraction=2) BigDecimal quarterBonusCap,@DecimalMin("0") @Digits(integer=5,fraction=2) BigDecimal quarterDeductionCap,
    List<@Valid QualitativeDimensionRequest> qualitativeDimensions,List<@Valid QualitativeRoleRequest> qualitativeRoles,
    @Digits(integer=1,fraction=2) BigDecimal qualitativeAdjustK) {
    /** 兼容旧调用方（历史测试与脚本）：不传本场配置时沿用模板里的旧配置。 */
    public ApplyTemplateRequest(Long templateId,Long batchId,YearMonth effectiveMonth,String effectiveQuarter,Boolean publish,java.time.LocalDateTime dueAt,Long businessUnitId){
      this(templateId,batchId,effectiveMonth,effectiveQuarter,publish,dueAt,businessUnitId,null,null,null,null,null,null,null,null,null,null);
    }
  }
  /** 草稿方案改整场截止时刻；null 表示恢复按周期最后一天 23:59:59 兜底。 */
  public record SchemeDeadlineRequest(java.time.LocalDateTime dueAt) {}
  /** 缺项豁免：管理员为草稿写明豁免原因与人工核定总分，预览与发布共用同一结果。 */
  public record WaiverRequest(@NotBlank @Size(max=1000) String reason,@NotNull @DecimalMin("0") @DecimalMax("100") @Digits(integer=5,fraction=2) BigDecimal score) {}
  public record ComponentEvaluationRequest(@NotNull Long employeeId, @NotNull YearMonth month, Long scopeId, @NotNull @DecimalMin("0") @jakarta.validation.constraints.Digits(integer=5,fraction=2) BigDecimal score, @NotBlank String comment) {}
  public record StationWeightItem(@NotNull Long stationId,@NotNull @DecimalMin("0") @Digits(integer=5,fraction=2) BigDecimal weight) {}
  public record StationWeightRequest(@NotNull Long employeeId,@NotNull YearMonth month,@NotEmpty List<@Valid StationWeightItem> stations) {}
  public record OverrideRequest(@NotNull Long employeeId, @NotNull YearMonth month, @NotNull @DecimalMin("0") @jakarta.validation.constraints.Digits(integer=5,fraction=2) BigDecimal score, @NotBlank String reason) {}
  public record AdjustmentRequest(@NotNull Long employeeId, @NotNull YearMonth month, @Pattern(regexp="BONUS|DEDUCTION") String type, @NotNull @DecimalMin(value="0",inclusive=false) @jakarta.validation.constraints.Digits(integer=5,fraction=2) BigDecimal points, @NotBlank String reason, Long evidenceFileId, Long categoryId) {}
  public record PublishRequest(String waiverReason, @DecimalMin("0") @DecimalMax("100") @jakarta.validation.constraints.Digits(integer=5,fraction=2) BigDecimal overrideScore, Boolean scoreOnly, String scoreOnlyReason) {
    public PublishRequest(String waiverReason,BigDecimal overrideScore){this(waiverReason,overrideScore,null,null);}
  }
  public record ReopenRequest(@NotBlank String reason) {}
  public record QuarterComponentRequest(@NotNull Long employeeId,@NotNull @Pattern(regexp="[0-9]{4}-Q[1-4]") String quarter,Long scopeId,@NotNull @DecimalMin("0") @Digits(integer=5,fraction=2) BigDecimal score,@NotBlank String comment) {}
  public record QuarterAdjustmentRequest(@NotNull Long employeeId,@NotNull @Pattern(regexp="[0-9]{4}-Q[1-4]") String quarter,@Pattern(regexp="BONUS|DEDUCTION") String type,@NotNull @DecimalMin(value="0",inclusive=false) @Digits(integer=5,fraction=2) BigDecimal points,@NotBlank String reason,Long evidenceFileId,Long categoryId) {}
  public record PeriodComponentRequest(@NotNull Long employeeId,@NotNull @Pattern(regexp="MONTH|QUARTER") String period,YearMonth month,@Pattern(regexp="[0-9]{4}-Q[1-4]") String quarter,Long scopeId,@NotNull @DecimalMin("0") @Digits(integer=5,fraction=2) BigDecimal score,@NotBlank String comment) {}
  public record PeriodAdjustmentRequest(@NotNull Long employeeId,@NotNull @Pattern(regexp="MONTH|QUARTER") String period,YearMonth month,@Pattern(regexp="[0-9]{4}-Q[1-4]") String quarter,@Pattern(regexp="BONUS|DEDUCTION") String type,@NotNull @DecimalMin(value="0",inclusive=false) @Digits(integer=5,fraction=2) BigDecimal points,@NotBlank String reason,Long evidenceFileId,Long categoryId) {}

  @GetMapping("/templates")
  public ApiResponse<List<Map<String,Object>>> templates() {
    permissions.require(Permissions.EVALUATION_VIEW); permissions.requireNonEmployee();
    var templates=db.queryForList("""
      select t.*,creator.display_name creator_name,updater.display_name updater_name,
        (select count(*) from score_scheme s where s.template_id=t.id and s.status<>'DELETED') applied_count
      from evaluation_template t
      join sys_user creator on creator.id=t.created_by
      join sys_user updater on updater.id=t.updated_by
      where t.status<>'DELETED'
      order by t.status='ACTIVE' desc,t.updated_at desc,t.id desc
      """);
    for(var template:templates){Long id=((Number)template.get("id")).longValue();putQualitativeConfig(template,TEMPLATE_QUALITATIVE_DIMENSION,"template_id",id);}
    return ApiResponse.ok(templates);
  }

  @GetMapping("/templates/{id}")
  public ApiResponse<Map<String,Object>> template(@PathVariable Long id) {
    permissions.require(Permissions.EVALUATION_VIEW); permissions.requireNonEmployee();
    var rows=db.queryForList("""
      select t.*,creator.display_name creator_name,updater.display_name updater_name,
        (select count(*) from score_scheme s where s.template_id=t.id and s.status<>'DELETED') applied_count
      from evaluation_template t
      join sys_user creator on creator.id=t.created_by
      join sys_user updater on updater.id=t.updated_by
      where t.id=? and t.status<>'DELETED'
      """,id);
    if(rows.isEmpty())throw new BusinessException(404,"评价模板不存在");
    Map<String,Object> template=new LinkedHashMap<>(rows.get(0));
    // 模板不再携带考试场次/任务成果/推送角色：这些是本场配置，只在生成方案时落到方案上。
    putQualitativeConfig(template,TEMPLATE_QUALITATIVE_DIMENSION,"template_id",id);
    return ApiResponse.ok(template);
  }

  @PostMapping("/templates")
  @Transactional
  public ApiResponse<Long> createTemplate(@Valid @RequestBody TemplateRequest q) {
    permissions.require(Permissions.EVALUATION_MANAGE); validateTemplate(q);
    Long userId=SecurityUtils.current().id();
    db.update("insert into evaluation_template(name,description,period_type,exam_enabled,exam_weight,exam_max_score,task_enabled,task_weight,task_max_score,mentor_enabled,mentor_weight,mentor_max_score,station_enabled,station_weight,station_max_score,station_aggregation_mode,training_enabled,training_weight,training_max_score,defense_enabled,defense_weight,defense_max_score,defense_scope,quarter_month1_weight,quarter_month2_weight,quarter_month3_weight,bonus_cap,quarter_bonus_cap,quarter_deduction_cap,deduction_cap,dimension_version,skill_mentor_enabled,skill_mentor_weight,skill_mentor_max_score,tech_manager_enabled,tech_manager_weight,tech_manager_max_score,area_manager_enabled,area_manager_weight,area_manager_max_score,class_teacher_enabled,class_teacher_weight,class_teacher_max_score,qualitative_enabled,qualitative_weight,qualitative_max_score,qualitative_adjust_k,created_by,updated_by) values(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
      q.name().trim(),blankToNull(q.description()),q.periodType(),q.examEnabled(),q.examWeight(),q.examMaxScore(),q.taskEnabled(),q.taskWeight(),q.taskMaxScore(),false,BigDecimal.ZERO,new BigDecimal("100"),q.stationEnabled(),q.stationWeight(),q.stationMaxScore(),stationMode(q.stationAggregationMode()),false,BigDecimal.ZERO,new BigDecimal("100"),q.defenseEnabled(),zero(q.defenseWeight()),maxScore(q.defenseMaxScore()),defenseScope(q.periodType()),q.quarterMonth1Weight(),q.quarterMonth2Weight(),q.quarterMonth3Weight(),q.bonusCap(),q.quarterBonusCap(),q.quarterDeductionCap(),q.deductionCap(),
      2,q.skillMentorEnabled(),q.skillMentorWeight(),q.skillMentorMaxScore(),q.techManagerEnabled(),q.techManagerWeight(),q.techManagerMaxScore(),q.areaManagerEnabled(),q.areaManagerWeight(),q.areaManagerMaxScore(),q.classTeacherEnabled(),q.classTeacherWeight(),q.classTeacherMaxScore(),q.qualitativeEnabled(),q.qualitativeWeight(),q.qualitativeMaxScore(),q.qualitativeAdjustK(),userId,userId);
    Long id=db.queryForObject("select last_insert_id()",Long.class);replaceQualitativeConfig(TEMPLATE_QUALITATIVE_DIMENSION,"template_id",id,q.qualitativeDimensions(),List.of());audit.log("CREATE_EVALUATION_TEMPLATE","EVALUATION_TEMPLATE",id,null,q);return ApiResponse.ok(id);
  }

  @PutMapping("/templates/{id}")
  @Transactional
  public ApiResponse<Void> updateTemplate(@PathVariable Long id,@Valid @RequestBody TemplateRequest q) {
    permissions.require(Permissions.EVALUATION_MANAGE);validateTemplate(q);
    Map<String,Object> before=db.queryForMap("select * from evaluation_template where id=? and status<>'DELETED'",id);
    db.update("update evaluation_template set name=?,description=?,period_type=?,exam_enabled=?,exam_weight=?,exam_max_score=?,task_enabled=?,task_weight=?,task_max_score=?,mentor_enabled=?,mentor_weight=?,mentor_max_score=?,station_enabled=?,station_weight=?,station_max_score=?,station_aggregation_mode=?,training_enabled=?,training_weight=?,training_max_score=?,defense_enabled=?,defense_weight=?,defense_max_score=?,defense_scope=?,quarter_month1_weight=?,quarter_month2_weight=?,quarter_month3_weight=?,bonus_cap=?,quarter_bonus_cap=?,quarter_deduction_cap=?,deduction_cap=?,dimension_version=?,skill_mentor_enabled=?,skill_mentor_weight=?,skill_mentor_max_score=?,tech_manager_enabled=?,tech_manager_weight=?,tech_manager_max_score=?,area_manager_enabled=?,area_manager_weight=?,area_manager_max_score=?,class_teacher_enabled=?,class_teacher_weight=?,class_teacher_max_score=?,qualitative_enabled=?,qualitative_weight=?,qualitative_max_score=?,qualitative_adjust_k=?,updated_by=? where id=? and status<>'DELETED'",
      q.name().trim(),blankToNull(q.description()),q.periodType(),q.examEnabled(),q.examWeight(),q.examMaxScore(),q.taskEnabled(),q.taskWeight(),q.taskMaxScore(),false,BigDecimal.ZERO,new BigDecimal("100"),q.stationEnabled(),q.stationWeight(),q.stationMaxScore(),stationMode(q.stationAggregationMode()),false,BigDecimal.ZERO,new BigDecimal("100"),q.defenseEnabled(),zero(q.defenseWeight()),maxScore(q.defenseMaxScore()),defenseScope(q.periodType()),q.quarterMonth1Weight(),q.quarterMonth2Weight(),q.quarterMonth3Weight(),q.bonusCap(),q.quarterBonusCap(),q.quarterDeductionCap(),q.deductionCap(),
      2,q.skillMentorEnabled(),q.skillMentorWeight(),q.skillMentorMaxScore(),q.techManagerEnabled(),q.techManagerWeight(),q.techManagerMaxScore(),q.areaManagerEnabled(),q.areaManagerWeight(),q.areaManagerMaxScore(),q.classTeacherEnabled(),q.classTeacherWeight(),q.classTeacherMaxScore(),q.qualitativeEnabled(),q.qualitativeWeight(),q.qualitativeMaxScore(),q.qualitativeAdjustK(),SecurityUtils.current().id(),id);
    replaceQualitativeConfig(TEMPLATE_QUALITATIVE_DIMENSION,"template_id",id,q.qualitativeDimensions(),List.of());
    audit.log("UPDATE_EVALUATION_TEMPLATE","EVALUATION_TEMPLATE",id,before,q);return ApiResponse.ok(null);
  }

  @PostMapping("/templates/{id}/copy")
  @Transactional
  public ApiResponse<Long> copyTemplate(@PathVariable Long id) {
    permissions.require(Permissions.EVALUATION_MANAGE);
    Map<String,Object> source=db.queryForMap("select * from evaluation_template where id=? and status<>'DELETED'",id);
    Long userId=SecurityUtils.current().id();
    db.update("insert into evaluation_template(name,description,period_type,status,exam_enabled,exam_weight,exam_max_score,task_enabled,task_weight,task_max_score,mentor_enabled,mentor_weight,mentor_max_score,station_enabled,station_weight,station_max_score,station_aggregation_mode,training_enabled,training_weight,training_max_score,defense_enabled,defense_weight,defense_max_score,defense_scope,quarter_month1_weight,quarter_month2_weight,quarter_month3_weight,bonus_cap,quarter_bonus_cap,quarter_deduction_cap,deduction_cap,dimension_version,skill_mentor_enabled,skill_mentor_weight,skill_mentor_max_score,tech_manager_enabled,tech_manager_weight,tech_manager_max_score,area_manager_enabled,area_manager_weight,area_manager_max_score,class_teacher_enabled,class_teacher_weight,class_teacher_max_score,qualitative_enabled,qualitative_weight,qualitative_max_score,qualitative_adjust_k,created_by,updated_by) select concat(name,' - 副本'),description,period_type,'ACTIVE',exam_enabled,exam_weight,exam_max_score,task_enabled,task_weight,task_max_score,mentor_enabled,mentor_weight,mentor_max_score,station_enabled,station_weight,station_max_score,station_aggregation_mode,training_enabled,training_weight,training_max_score,defense_enabled,defense_weight,defense_max_score,defense_scope,quarter_month1_weight,quarter_month2_weight,quarter_month3_weight,bonus_cap,quarter_bonus_cap,quarter_deduction_cap,deduction_cap,dimension_version,skill_mentor_enabled,skill_mentor_weight,skill_mentor_max_score,tech_manager_enabled,tech_manager_weight,tech_manager_max_score,area_manager_enabled,area_manager_weight,area_manager_max_score,class_teacher_enabled,class_teacher_weight,class_teacher_max_score,qualitative_enabled,qualitative_weight,qualitative_max_score,qualitative_adjust_k,?,? from evaluation_template where id=?",userId,userId,id);
    Long created=db.queryForObject("select last_insert_id()",Long.class);db.update("insert into evaluation_template_qualitative_dimension(template_id,dimension_code,label,weight,sort_order) select ?,dimension_code,label,weight,sort_order from evaluation_template_qualitative_dimension where template_id=?",created,id);audit.log("COPY_EVALUATION_TEMPLATE","EVALUATION_TEMPLATE",created,source,null);return ApiResponse.ok(created);
  }

  @DeleteMapping("/templates/{id}")
  public ApiResponse<Void> deleteTemplate(@PathVariable Long id) {
    permissions.require(Permissions.EVALUATION_MANAGE);
    Map<String,Object> before=db.queryForMap("select * from evaluation_template where id=? and status<>'DELETED'",id);
    db.update("update evaluation_template set status='DELETED',updated_by=? where id=?",SecurityUtils.current().id(),id);
    audit.log("DELETE_EVALUATION_TEMPLATE","EVALUATION_TEMPLATE",id,before,null);return ApiResponse.ok(null);
  }

  @PostMapping("/templates/apply")
  @Transactional
  public ApiResponse<Long> applyTemplate(@Valid @RequestBody ApplyTemplateRequest q) {
    permissions.require(Permissions.EVALUATION_MANAGE);
    Map<String,Object> template=db.queryForMap("select * from evaluation_template where id=? and status='ACTIVE'",q.templateId());
    requireEightDimension(template,"模板");
    String periodType=periodType(template.get("period_type"));
    String quarterKey=null;java.time.LocalDate effectiveMonth=q.effectiveMonth().atDay(1);
    if("QUARTER".equals(periodType)){
      quarterKey=q.effectiveQuarter()==null?quarterKey(q.effectiveMonth()):q.effectiveQuarter();
      java.time.YearMonth start=EvaluationService.quarterStart(quarterKey);
      if(!start.equals(q.effectiveMonth()))throw new BusinessException(400,"季度方案的生效月份必须是该季度的首月（"+start+"）");
      effectiveMonth=start.atDay(1);
    }
    validateDueAt(q.dueAt(),effectiveMonth);
    requireApplicableBusinessUnit(q.batchId(),q.businessUnitId(),periodType,effectiveMonth);
    // 旧方案作废后重新应用：先清掉挂在已删除方案上的残留任务/评分人/未发布草稿，发布后才能按唯一键重新生成。
    invalidation.purgeDeletedSchemeResidue(q.batchId(),periodType,effectiveMonth,q.businessUnitId(),SecurityUtils.current().id());
    Integer version=db.queryForObject("select coalesce(max(version),0)+1 from score_scheme where batch_id=?",Integer.class,q.batchId());
    db.update("insert into score_scheme(batch_id,name,business_unit_id,template_id,period_type,version,effective_month,effective_quarter,exam_enabled,exam_weight,exam_max_score,task_enabled,task_weight,task_max_score,mentor_enabled,mentor_weight,mentor_max_score,station_enabled,station_weight,station_max_score,station_aggregation_mode,training_enabled,training_weight,training_max_score,defense_enabled,defense_weight,defense_max_score,defense_scope,quarter_month1_weight,quarter_month2_weight,quarter_month3_weight,bonus_cap,quarter_bonus_cap,quarter_deduction_cap,deduction_cap,dimension_version,skill_mentor_enabled,skill_mentor_weight,skill_mentor_max_score,tech_manager_enabled,tech_manager_weight,tech_manager_max_score,area_manager_enabled,area_manager_weight,area_manager_max_score,class_teacher_enabled,class_teacher_weight,class_teacher_max_score,qualitative_enabled,qualitative_weight,qualitative_max_score,qualitative_adjust_k,due_at,created_by) select ?,?,?,id,period_type,?,?,?,exam_enabled,exam_weight,exam_max_score,task_enabled,task_weight,task_max_score,mentor_enabled,mentor_weight,mentor_max_score,station_enabled,station_weight,station_max_score,station_aggregation_mode,training_enabled,training_weight,training_max_score,defense_enabled,defense_weight,defense_max_score,defense_scope,quarter_month1_weight,quarter_month2_weight,quarter_month3_weight,case when period_type='QUARTER' then 0 else 10 end,case when period_type='QUARTER' then 10 else 0 end,case when period_type='QUARTER' then 10 else 0 end,case when period_type='QUARTER' then 0 else 10 end,dimension_version,skill_mentor_enabled,skill_mentor_weight,skill_mentor_max_score,tech_manager_enabled,tech_manager_weight,tech_manager_max_score,area_manager_enabled,area_manager_weight,area_manager_max_score,class_teacher_enabled,class_teacher_weight,class_teacher_max_score,qualitative_enabled,qualitative_weight,qualitative_max_score,1.00,?,? from evaluation_template where id=?",
      q.batchId(),schemeName(q.name()),q.businessUnitId(),version,effectiveMonth,quarterKey,q.dueAt(),SecurityUtils.current().id(),q.templateId());
    Long id=db.queryForObject("select last_insert_id()",Long.class);
    // 模板只带四维子权重这类规则；考试场次、任务成果、推送角色、加减分上限一律由本场配置决定。
    db.update("insert into score_scheme_qualitative_dimension(scheme_id,dimension_code,label,weight,sort_order) select ?,dimension_code,label,weight,sort_order from evaluation_template_qualitative_dimension where template_id=?",id,q.templateId());
    // 考试场次 / 任务成果 / 定性推送角色只认本场配置；模板里的旧配置不再参与生成方案。
    if(q.examSourceWeights()!=null||q.taskSourceWeights()!=null)replaceSourceWeights("score_scheme_source_weight","scheme_id",id,q.examSourceWeights(),q.taskSourceWeights());
    if(q.qualitativeDimensions()!=null||q.qualitativeRoles()!=null)replaceQualitativeConfig(SCHEME_QUALITATIVE_DIMENSION,"scheme_id",id,q.qualitativeDimensions(),q.qualitativeRoles());
    if(q.qualitativeAdjustK()!=null)db.update("update score_scheme set qualitative_adjust_k=? where id=?",q.qualitativeAdjustK(),id);
    if(q.bonusCap()!=null||q.deductionCap()!=null||q.quarterBonusCap()!=null||q.quarterDeductionCap()!=null)
      db.update("update score_scheme set bonus_cap=coalesce(?,bonus_cap),deduction_cap=coalesce(?,deduction_cap),quarter_bonus_cap=coalesce(?,quarter_bonus_cap),quarter_deduction_cap=coalesce(?,quarter_deduction_cap) where id=?",q.bonusCap(),q.deductionCap(),q.quarterBonusCap(),q.quarterDeductionCap(),id);
    requireGeneratedSchemeConfig(id,q);
    // 推送角色属于方案层：只在生成方案时校验（五类之内、不可重复），模板保存不校验角色。
    if(q.qualitativeRoles()!=null&&!q.qualitativeRoles().isEmpty())QualitativeTemplateRules.validateRoles(q.qualitativeRoles().stream().map(QualitativeRoleRequest::roleCode).toList());
    if(Boolean.TRUE.equals(q.publish()))publishScheme(id);
    audit.log("GENERATE_SCORE_SCHEME","SCORE_SCHEME",id,template,q);return ApiResponse.ok(id);
  }
  /** 方案名允许重名（只用于展示与检索），空白按未命名处理。 */
  private static String schemeName(String name){return name==null||name.isBlank()?null:name.trim();}
  /**
   * 「提交了哪一类就校验哪一类」：前端在生成方案时按已启用维度分别提交本场配置（考试/任务/定性），
   * 提交了某类且该维度已启用、却一条配置都没有时拒绝生成并给出中文提示；未提交的类不做要求，也不产生缺项。
   * 一个本场配置都不传的老调用保持历史行为（不从模板拷贝明细，也不报错）。
   */
  private void requireGeneratedSchemeConfig(Long schemeId,ApplyTemplateRequest q){
    boolean examSubmitted=q.examSourceWeights()!=null,taskSubmitted=q.taskSourceWeights()!=null;
    boolean qualitativeSubmitted=q.qualitativeDimensions()!=null||q.qualitativeRoles()!=null;
    if(!examSubmitted&&!taskSubmitted&&!qualitativeSubmitted)return;
    var scheme=db.queryForMap("select exam_enabled,task_enabled,qualitative_enabled from score_scheme where id=?",schemeId);
    if(examSubmitted&&flag(scheme.get("exam_enabled"))&&db.queryForObject("select count(*) from score_scheme_source_weight where scheme_id=? and component_type='EXAM'",Integer.class,schemeId)==0)
      throw new BusinessException(400,"方案启用了考试维度，请选择参与的考试场次后再生成方案");
    if(taskSubmitted&&flag(scheme.get("task_enabled"))&&db.queryForObject("select count(*) from score_scheme_source_weight where scheme_id=? and component_type='TASK'",Integer.class,schemeId)==0)
      throw new BusinessException(400,"方案启用了任务成果维度，请选择参与的任务成果后再生成方案");
    if(qualitativeSubmitted&&flag(scheme.get("qualitative_enabled"))&&db.queryForObject("select count(*) from score_scheme_qualitative_dimension where scheme_id=?",Integer.class,schemeId)==0)
      throw new BusinessException(400,"方案启用了定性评价，请填写四维子权重与推送角色后再生成方案");
    if(qualitativeSubmitted&&flag(scheme.get("qualitative_enabled"))&&db.queryForObject("select count(*) from score_scheme_qualitative_role where scheme_id=?",Integer.class,schemeId)==0)
      throw new BusinessException(400,"方案启用了定性评价，请勾选至少一个推送角色后再生成方案");
  }
  private static boolean flag(Object value){return Boolean.TRUE.equals(value)||value instanceof Number number&&number.intValue()!=0;}
  static String quarterKey(YearMonth month){return month.getYear()+"-Q"+((month.getMonthValue()-1)/3+1);}

  /**
   * 应用模板时的板块校验：板块必须存在；同一批次 + 同期间 + 同板块只允许应用一次（不同板块互不影响）。
   * 不传板块（null）= 不限板块，沿用既有行为，不做重复校验。
   */
  private void requireApplicableBusinessUnit(Long batchId,Long businessUnitId,String periodType,java.time.LocalDate effectiveMonth){
    if(businessUnitId==null)return;
    var units=db.queryForList("select id,name from business_unit where id=?",businessUnitId);
    if(units.isEmpty())throw new BusinessException(400,"所选板块不存在");
    // 已删除的方案不再占位：否则旧方案作废后同板块同期间永远无法重新应用（与方案列表 status<>'DELETED' 同口径）。
    Integer used=db.queryForObject("select count(*) from score_scheme where batch_id=? and period_type=? and effective_month=? and business_unit_id=? and status not in ('RETIRED','DELETED')",Integer.class,batchId,periodType,effectiveMonth,businessUnitId);
    if(used!=null&&used>0)throw new BusinessException(409,"该批次在此期间的「"+units.get(0).get("name")+"」板块已经应用过方案，不能重复应用；不同板块可以各应用一次");
  }

  /** 应用模板时的板块下拉：只列该批次下实际有在职员工的板块，前端默认选人数最多的那个。 */
  @GetMapping("/templates/apply-units")
  public ApiResponse<List<Map<String,Object>>> applyUnits(@RequestParam Long batchId){
    permissions.require(Permissions.EVALUATION_MANAGE);
    return ApiResponse.ok(db.queryForList("select bu.id,bu.name,bu.enabled,count(e.id) employees from business_unit bu join employee e on e.business_unit_id=bu.id and e.status='ACTIVE' and e.batch_id=? group by bu.id,bu.name,bu.enabled order by employees desc,bu.name",batchId));
  }

  @GetMapping("/source-options")
  public ApiResponse<Map<String,Object>> sourceOptions(){
    permissions.require(Permissions.EVALUATION_MANAGE);
    Map<String,Object> result=new LinkedHashMap<>();
    result.put("tasks",db.queryForList("select id,title name,deadline from challenge_task order by deadline desc,id desc"));
    // 考试下拉合并在线考试计划与历史导入考试：两张表 id 会撞号，必须带来源前缀区分。
    List<Map<String,Object>> exams=new ArrayList<>();
    for(var row:db.queryForList("select id,name,score_month from exam_plan where status='PUBLISHED' order by score_month desc,id desc"))
      exams.add(examSourceOption(ExamSourceRef.PLAN,row));
    for(var row:db.queryForList("select x.id,x.name,x.score_month from legacy_exam x join history_import_batch b on b.id=x.batch_id where x.active=true and b.status='PUBLISHED' order by x.score_month desc,x.id desc"))
      exams.add(examSourceOption(ExamSourceRef.LEGACY,row));
    exams.sort(Comparator.comparing((Map<String,Object> x)->ExamMonthBucket.dateOf(x.get("score_month")),Comparator.nullsLast(Comparator.<java.time.LocalDate>reverseOrder()))
      .thenComparing(x->String.valueOf(x.get("sourceCode"))));
    result.put("exams",exams);result.put("examMonthBuckets",ExamMonthBucket.BUCKETS);
    return ApiResponse.ok(result);
  }

  private Map<String,Object> examSourceOption(String kind,Map<String,Object> row){
    Map<String,Object> option=new LinkedHashMap<>();
    option.put("id",row.get("id"));option.put("name",row.get("name"));option.put("score_month",row.get("score_month"));
    option.put("sourceKind",kind);option.put("sourceId",row.get("id"));option.put("sourceCode",ExamSourceRef.code(kind,(Number)row.get("id")));
    option.put("monthBucket",ExamMonthBucket.of(row.get("score_month")));
    return option;
  }

  @GetMapping("/overview")
  public ApiResponse<Map<String,Object>> overview(@RequestParam YearMonth month) {
    permissions.require(Permissions.EVALUATION_VIEW);
    var filter=permissions.employeeFilter("e");
    var employeeArgs=new ArrayList<Object>(filter.args());employeeArgs.add(month.atDay(1));
    Integer total=db.queryForObject("select count(*) from employee e where e.status='ACTIVE'"+filter.sql(),Integer.class,filter.args().toArray());
    Integer covered=db.queryForObject("select count(*) from employee e where e.status='ACTIVE'"+filter.sql()+" and exists(select 1 from score_scheme sc where sc.batch_id=e.batch_id and sc.status='PUBLISHED' and sc.effective_month<=?)",Integer.class,employeeArgs.toArray());
    var summaryArgs=new ArrayList<Object>();summaryArgs.add(month.toString());summaryArgs.addAll(filter.args());
    List<Map<String,Object>> summaries=db.queryForList("select s.status,s.missing_items from score_summary s join employee e on e.id=s.employee_id where s.summary_type='MONTH' and s.period_key=?"+filter.sql()+" and s.version=(select max(x.version) from score_summary x where x.employee_id=s.employee_id and x.summary_type=s.summary_type and x.period_key=s.period_key)",summaryArgs.toArray());
    int draft=(int)summaries.stream().filter(x->"DRAFT".equals(x.get("status"))).count();
    int published=(int)summaries.stream().filter(x->"PUBLISHED".equals(x.get("status"))).count();
    int missing=(int)summaries.stream().filter(x->!Objects.toString(x.get("missing_items"),"").isBlank()).count();
    Map<String,Object> result=new LinkedHashMap<>();result.put("month",month.toString());result.put("totalEmployees",total);result.put("schemeCoveredEmployees",covered);result.put("draftSummaries",draft);result.put("publishedSummaries",published);result.put("missingSummaries",missing);
    result.put("pendingManualScores",pendingManualScores(month));
    result.put("pendingDefenseScores",monthlyCandidates(month,null,null,null,null).data().stream().filter(x->((List<?>)x.get("missingItems")).contains("DEFENSE")).count());
    result.put("unassignedRatingTasks",SecurityUtils.current().can(Permissions.EVALUATION_MANAGE)?db.queryForObject("select count(*) from evaluation_rating_task t where t.period_month=? and t.status='ACTIVE' and not exists(select 1 from evaluation_rating_reviewer r where r.task_id=t.id and r.status='ACTIVE')",Integer.class,month.atDay(1)):0);
    result.put("pendingTaskReviews",pendingTaskReviews());result.put("pendingExamReviews",pendingExamReviews());result.put("unpublishedExamResults",unpublishedExamResults());
    return ApiResponse.ok(result);
  }

  @GetMapping("/schemes")
  public ApiResponse<List<Map<String,Object>>> schemes(@RequestParam(required=false) Long batchId) {
    permissions.require(Permissions.EVALUATION_VIEW); permissions.requireNonEmployee();
    String select="select s.*,t.name template_name,b.name batch_name,bu.name business_unit_name from score_scheme s left join evaluation_template t on t.id=s.template_id join talent_batch b on b.id=s.batch_id left join business_unit bu on bu.id=s.business_unit_id where s.status<>'DELETED'";
    return ApiResponse.ok(batchId == null ? db.queryForList(select+" order by s.effective_month desc,s.batch_id,s.version desc") : db.queryForList(select+" and s.batch_id=? order by s.effective_month desc,s.version desc", batchId));
  }

  @GetMapping("/schemes/{id}")
  public ApiResponse<Map<String,Object>> scheme(@PathVariable Long id) {
    permissions.require(Permissions.EVALUATION_VIEW); permissions.requireNonEmployee();
    var rows=db.queryForList("""
      select s.*,t.name template_name,b.name batch_name,bu.name business_unit_name,creator.display_name creator_name,publisher.display_name publisher_name
      from score_scheme s
      left join evaluation_template t on t.id=s.template_id
      join talent_batch b on b.id=s.batch_id
      left join business_unit bu on bu.id=s.business_unit_id
      left join sys_user creator on creator.id=s.created_by
      left join sys_user publisher on publisher.id=s.published_by
      where s.id=? and s.status<>'DELETED'
      """,id);
    if(rows.isEmpty())throw new BusinessException(404,"评分方案不存在");
    Map<String,Object> scheme=new LinkedHashMap<>(rows.get(0));
    scheme.put("examSourceWeights",sourceWeightDetails("score_scheme_source_weight","scheme_id",id,"EXAM"));
    scheme.put("taskSourceWeights",sourceWeightDetails("score_scheme_source_weight","scheme_id",id,"TASK"));
    putQualitativeConfig(scheme,SCHEME_QUALITATIVE_DIMENSION,"scheme_id",id);
    return ApiResponse.ok(scheme);
  }

  @PostMapping("/schemes/{id}/draft")
  public ApiResponse<Long> createDraftFromPublished(@PathVariable Long id){
    permissions.require(Permissions.EVALUATION_MANAGE);
    Map<String,Object> source=db.queryForMap("select * from score_scheme where id=? and status in ('PUBLISHED','RETIRED')",id);
    Long batch=((Number)source.get("batch_id")).longValue();
    Integer version=db.queryForObject("select coalesce(max(version),0)+1 from score_scheme where batch_id=?",Integer.class,batch);
    db.update("insert into score_scheme(batch_id,template_id,period_type,version,effective_month,effective_quarter,exam_enabled,exam_weight,exam_max_score,task_enabled,task_weight,task_max_score,mentor_enabled,mentor_weight,mentor_max_score,station_enabled,station_weight,station_max_score,station_aggregation_mode,training_enabled,training_weight,training_max_score,defense_enabled,defense_weight,defense_max_score,defense_scope,quarter_month1_weight,quarter_month2_weight,quarter_month3_weight,bonus_cap,quarter_bonus_cap,quarter_deduction_cap,deduction_cap,dimension_version,skill_mentor_enabled,skill_mentor_weight,skill_mentor_max_score,tech_manager_enabled,tech_manager_weight,tech_manager_max_score,area_manager_enabled,area_manager_weight,area_manager_max_score,class_teacher_enabled,class_teacher_weight,class_teacher_max_score,qualitative_enabled,qualitative_weight,qualitative_max_score,qualitative_adjust_k,due_at,created_by) select batch_id,template_id,period_type,?,effective_month,effective_quarter,exam_enabled,exam_weight,exam_max_score,task_enabled,task_weight,task_max_score,mentor_enabled,mentor_weight,mentor_max_score,station_enabled,station_weight,station_max_score,station_aggregation_mode,training_enabled,training_weight,training_max_score,case when period_type='MONTH' and defense_scope='QUARTER' then false else defense_enabled end,case when period_type='MONTH' and defense_scope='QUARTER' then 0 else defense_weight end,defense_max_score,case when period_type='QUARTER' then 'QUARTER' else 'MONTH' end,quarter_month1_weight,quarter_month2_weight,quarter_month3_weight,bonus_cap,quarter_bonus_cap,quarter_deduction_cap,deduction_cap,dimension_version,skill_mentor_enabled,skill_mentor_weight,skill_mentor_max_score,tech_manager_enabled,tech_manager_weight,tech_manager_max_score,area_manager_enabled,area_manager_weight,area_manager_max_score,class_teacher_enabled,class_teacher_weight,class_teacher_max_score,qualitative_enabled,qualitative_weight,qualitative_max_score,qualitative_adjust_k,due_at,? from score_scheme where id=?",version,SecurityUtils.current().id(),id);
    Long created=db.queryForObject("select last_insert_id()",Long.class);db.update("insert into score_scheme_source_weight(scheme_id,component_type,source_kind,source_id,weight) select ?,component_type,source_kind,source_id,weight from score_scheme_source_weight where scheme_id=?",created,id);copySchemeQualitativeConfig(id,created);audit.log("COPY_SCORE_SCHEME_TO_DRAFT","SCORE_SCHEME",created,source,null);return ApiResponse.ok(created);
  }

  /**
   * 草稿方案改「整场截止时刻」：只影响之后新生成的评分任务，已生成任务的时间不追溯修改。
   * 已发布方案不再按方案维护截止时间（历史结果不重算），需要延后请对具体评分任务走「调整时限」。
   */
  @PutMapping("/schemes/{id}/deadline")
  @Transactional
  public ApiResponse<Void> updateSchemeDeadline(@PathVariable Long id,@Valid @RequestBody SchemeDeadlineRequest q){
    permissions.require(Permissions.EVALUATION_MANAGE);
    Map<String,Object> scheme=db.queryForMap("select * from score_scheme where id=? and status<>'DELETED'",id);
    if(!"DRAFT".equals(scheme.get("status")))throw new BusinessException(400,"只能修改草稿方案的截止时间；已发布方案请在评分任务详情里点「调整时限／个人补评分」单独延后");
    validateDueAt(q.dueAt(),EvaluationSchemeInvalidationService.periodStart(scheme));
    db.update("update score_scheme set due_at=? where id=?",q.dueAt(),id);
    audit.log("UPDATE_SCORE_SCHEME_DEADLINE","SCORE_SCHEME",id,scheme,q);return ApiResponse.ok(null);
  }

  @DeleteMapping("/schemes/{id}")
  @Transactional
  public ApiResponse<Void> deleteScheme(@PathVariable Long id){
    permissions.require(Permissions.EVALUATION_MANAGE);
    Map<String,Object> before=db.queryForMap("select * from score_scheme where id=? and status<>'DELETED'",id);
    if("DRAFT".equals(before.get("status")))db.update("delete from score_scheme where id=?",id);
    else{
      // 已有真实评分明细的方案不允许删除，避免把已提交成绩一起作废；没有明细才走级联失效。
      invalidation.requireNoSubmittedDetails(before);
      db.update("update score_scheme set status='DELETED' where id=?",id);
      // 软删必须级联失效：任务关闭、评分人移出、未发布草稿清理，导师端待办才不会继续显示废任务。
      invalidation.invalidateDeletedScheme(before,SecurityUtils.current().id());
    }
    audit.log("DELETE_SCORE_SCHEME","SCORE_SCHEME",id,before,null);return ApiResponse.ok(null);
  }

  @PostMapping("/schemes/{id}/publish")
  @Transactional
  public ApiResponse<Void> publishScheme(@PathVariable Long id) {
    permissions.require(Permissions.EVALUATION_MANAGE);
    Map<String,Object> scheme = db.queryForMap("select * from score_scheme where id=?",id);
    if (!"DRAFT".equals(scheme.get("status"))) throw new BusinessException(400,"仅草稿方案可以发布");
    requireEightDimensionScheme(scheme);
    // 只退役同板块的方案：不同板块各应用一次、互不影响；板块为空时按 null 安全比较，行为与改造前一致。
    db.update("update score_scheme set status='RETIRED' where batch_id=? and period_type=? and status='PUBLISHED' and business_unit_id <=> ?",scheme.get("batch_id"),periodType(scheme.get("period_type")),scheme.get("business_unit_id"));
    // 发布前清一遍已删除方案的残留：残留任务占着唯一键，新方案就会生成不出评分任务。
    invalidation.purgeDeletedSchemeResidue(((Number)scheme.get("batch_id")).longValue(),periodType(scheme.get("period_type")),EvaluationSchemeInvalidationService.periodStart(scheme),scheme.get("business_unit_id") instanceof Number unit?unit.longValue():null,SecurityUtils.current().id());
    db.update("update score_scheme set status='PUBLISHED',published_at=now(),published_by=? where id=?",SecurityUtils.current().id(),id);
    automation.afterSchemePublished(scheme);
    audit.log("PUBLISH_SCORE_SCHEME","SCORE_SCHEME",id,scheme,null);
    return ApiResponse.ok(null);
  }

  /**
   * 补推缺失评分人：按方案配置的定性推送角色逐一核对现有任务，用员工当前档案补齐缺失的评分人。
   * GET 是 dry-run 预览（只算不写库），POST 执行；只新增，不删除也不改动已有评分人与任务状态。
   */
  @GetMapping("/schemes/{id}/reviewer-backfill")
  public ApiResponse<Map<String,Object>> previewReviewerBackfill(@PathVariable Long id){
    permissions.require(Permissions.EVALUATION_MANAGE);
    return ApiResponse.ok(backfill.preview(id));
  }

  @PostMapping("/schemes/{id}/reviewer-backfill")
  @Transactional
  public ApiResponse<Map<String,Object>> executeReviewerBackfill(@PathVariable Long id){
    permissions.require(Permissions.EVALUATION_MANAGE);
    Map<String,Object> result=backfill.execute(id);
    // 审计只记汇总，不把逐任务名单塞进操作日志。
    Map<String,Object> summary=new LinkedHashMap<>(result);summary.remove("tasks");
    audit.log("BACKFILL_SCHEME_REVIEWERS","SCORE_SCHEME",id,null,summary);
    return ApiResponse.ok(result);
  }

  @GetMapping("/monthly/detail")
  public ApiResponse<Map<String,Object>> monthlyDetail(@RequestParam Long employeeId, @RequestParam YearMonth month) {
    permissions.require(Permissions.EVALUATION_VIEW); requireEvaluationEmployee(employeeId,month);
    permissions.requireNonEmployee();
    return ApiResponse.ok(monthlyDetailView(employeeId,month));
  }

  @GetMapping("/monthly/candidates")
  public ApiResponse<List<Map<String,Object>>> monthlyCandidates(@RequestParam YearMonth month,@RequestParam(required=false)Long classId,@RequestParam(required=false)Long classPositionId,@RequestParam(required=false)String keyword,@RequestParam(required=false)String status){
    return ApiResponse.ok(candidates("MONTH",month,null,classId,classPositionId,keyword,status));
  }

  /** 月度/季度共用同一套评分面板，候选人列表与状态口径保持一致。 */
  @GetMapping("/period/candidates")
  public ApiResponse<List<Map<String,Object>>> periodCandidates(@RequestParam @Pattern(regexp="MONTH|QUARTER") String period,@RequestParam(required=false)YearMonth month,@RequestParam(required=false) @Pattern(regexp="[0-9]{4}-Q[1-4]") String quarter,@RequestParam(required=false)Long classId,@RequestParam(required=false)Long classPositionId,@RequestParam(required=false)String keyword,@RequestParam(required=false)String status){
    boolean isQuarter="QUARTER".equals(period);
    if(isQuarter&&quarter==null)throw new BusinessException(400,"请选择季度");
    if(!isQuarter&&month==null)throw new BusinessException(400,"请选择月份");
    return ApiResponse.ok(candidates(period,month,quarter,classId,classPositionId,keyword,status));
  }

  @GetMapping("/period/detail")
  public ApiResponse<Map<String,Object>> periodDetail(@RequestParam Long employeeId,@RequestParam @Pattern(regexp="MONTH|QUARTER") String period,@RequestParam(required=false)YearMonth month,@RequestParam(required=false) @Pattern(regexp="[0-9]{4}-Q[1-4]") String quarter){
    permissions.require(Permissions.EVALUATION_VIEW);permissions.requireNonEmployee();
    if("QUARTER".equals(period)){
      if(quarter==null)throw new BusinessException(400,"请选择季度");
      requireQuarterEmployee(employeeId,quarter);
      return ApiResponse.ok(quarterDetailView(employeeId,quarter));
    }
    if(month==null)throw new BusinessException(400,"请选择月份");
    requireEvaluationEmployee(employeeId,month);
    return ApiResponse.ok(monthlyDetailView(employeeId,month));
  }

  /** 定性评价明细：raw、板块均值、样本数、k 与平衡后得分对所有可见人一致；各评分人四维明细只对管理端返回，其他角色仅见本人一条。 */
  @GetMapping("/qualitative/detail")
  public ApiResponse<Map<String,Object>> qualitativeDetail(@RequestParam Long employeeId,@RequestParam @Pattern(regexp="MONTH|QUARTER") String period,@RequestParam(required=false)YearMonth month,@RequestParam(required=false) @Pattern(regexp="[0-9]{4}-Q[1-4]") String quarter){
    permissions.require(Permissions.EVALUATION_VIEW);permissions.requireNonEmployee();
    Map<String,Object> detail;
    if("QUARTER".equals(period)){
      if(quarter==null)throw new BusinessException(400,"请选择季度");
      requireQuarterEmployee(employeeId,quarter);
      detail=qualitative.detail(period,employeeId,null,quarter);
    }else{
      if(month==null)throw new BusinessException(400,"请选择月份");
      requireEvaluationEmployee(employeeId,month);
      detail=qualitative.detail(period,employeeId,month,null);
    }
    // 已发布周期的定性口径取快照，月度与季度同一处理；重开期间同样固定展示上次发布口径。
    Map<String,Object> publishedQualitative="QUARTER".equals(period)
      ?publishedComponent(employeeId,"QUARTER",quarter,"quarter_snapshot","QUALITATIVE")
      :publishedComponent(employeeId,"MONTH",month.toString(),"component_snapshot","QUALITATIVE");
    String periodKey="QUARTER".equals(period)?quarter:month.toString();
    if(publishedQualitative!=null){
      detail.put("rawScore",publishedQualitative.get("rawScore"));detail.put("classAverage",publishedQualitative.get("classAverage"));
      detail.put("adjustK",publishedQualitative.get("adjustK"));detail.put("finalScore",publishedQualitative.get("balancedScore"));
      detail.put("sampleCount",publishedQualitative.get("sampleCount"));detail.put("submittedCount",publishedQualitative.get("submittedCount"));
      detail.put("requiredCount",publishedQualitative.get("requiredCount"));detail.put("scoreSource","SNAPSHOT");
      boolean draftExists=summaryDraftExists(employeeId,period,periodKey);
      detail.put("draftExists",draftExists);if(draftExists)detail.put("notice",DRAFT_NOTICE);
    }else detail.put("scoreSource","LIVE");
    if(!SecurityUtils.current().can(Permissions.EVALUATION_MANAGE)){
      long reviewerId=SecurityUtils.current().id();
      @SuppressWarnings("unchecked") List<Map<String,Object>> reviewers=(List<Map<String,Object>>)detail.get("reviewers");
      detail.put("reviewers",reviewers.stream().filter(row->row.get("reviewerUserId") instanceof Number id&&id.longValue()==reviewerId).toList());
    }
    return ApiResponse.ok(detail);
  }

  @PutMapping("/period/components/{component}")
  @Transactional
  public ApiResponse<Void> submitPeriodComponent(@PathVariable String component,@Valid @RequestBody PeriodComponentRequest q){
    if("QUARTER".equals(q.period())){
      if(q.quarter()==null)throw new BusinessException(400,"请选择季度");
      submitQuarterManual(component.toUpperCase(Locale.ROOT),q.employeeId(),q.quarter(),q.scopeId(),q.score(),q.comment());
    }else{
      if(q.month()==null)throw new BusinessException(400,"请选择月份");
      submitManual(component.toUpperCase(Locale.ROOT),q.employeeId(),q.month(),q.scopeId(),q.score(),q.comment());
    }
    return ApiResponse.ok(null);
  }

  @PostMapping("/period/adjustments")
  @Transactional
  public ApiResponse<Long> periodAdjustment(@Valid @RequestBody PeriodAdjustmentRequest q){
    if("QUARTER".equals(q.period())){
      if(q.quarter()==null)throw new BusinessException(400,"请选择季度");
      return quarterAdjustment(new QuarterAdjustmentRequest(q.employeeId(),q.quarter(),q.type(),q.points(),q.reason(),q.evidenceFileId(),q.categoryId()));
    }
    if(q.month()==null)throw new BusinessException(400,"请选择月份");
    return adjustment(new AdjustmentRequest(q.employeeId(),q.month(),q.type(),q.points(),q.reason(),q.evidenceFileId(),q.categoryId()));
  }

  private List<Map<String,Object>> candidates(String period,YearMonth month,String quarter,Long classId,Long classPositionId,String keyword,String status){
    permissions.require(Permissions.EVALUATION_VIEW);boolean isQuarter="QUARTER".equals(period);var user=SecurityUtils.current();String sql="select e.id,e.employee_no,e.name,e.class_id,e.class_position_id,b.name batch_name,cls.label class_name,cp.label class_position_name,s.name station_name from employee e left join talent_batch b on b.id=e.batch_id left join dictionary_item cls on cls.id=e.class_id and cls.type_code='CLASS' left join dictionary_item cp on cp.id=e.class_position_id and cp.type_code='CLASS_POSITION' left join service_station s on s.id=e.station_id where e.status='ACTIVE'";var args=new ArrayList<Object>();
    if("MENTORED".equals(user.dataScope())){
      if(isQuarter){sql+=" and (e.mentor_user_id=? or e.skill_mentor_user_id=? or exists(select 1 from evaluation_quarter_rating_task qt join evaluation_quarter_rating_reviewer qr on qr.task_id=qt.id and qr.status='ACTIVE' where qt.employee_id=e.id and qt.period_key=? and qt.status='ACTIVE' and qr.reviewer_user_id=?))";args.add(user.id());args.add(user.id());args.add(quarter);args.add(user.id());}
      else{sql+=" and (e.mentor_user_id=? or e.skill_mentor_user_id=? or exists(select 1 from evaluation_rating_task rt join evaluation_rating_reviewer rr on rr.task_id=rt.id and rr.status='ACTIVE' where rt.employee_id=e.id and rt.period_month=? and rt.status='ACTIVE' and rr.reviewer_user_id=?))";args.add(user.id());args.add(user.id());args.add(month.atDay(1));args.add(user.id());}
    }
    if("SELF".equals(user.dataScope())){sql+=" and e.user_id=?";args.add(user.id());}
    if(classId!=null){sql+=" and e.class_id=?";args.add(classId);}
    if(classPositionId!=null){sql+=" and e.class_position_id=?";args.add(classPositionId);}
    if(keyword!=null&&!keyword.isBlank()){sql+=" and (e.name like ? or e.employee_no like ?)";String value="%"+keyword.trim()+"%";args.add(value);args.add(value);}
    sql+=" order by b.name,e.employee_no,e.id";var result=new ArrayList<Map<String,Object>>();
    for(var employee:db.queryForList(sql,args.toArray())){Long employeeId=((Number)employee.get("id")).longValue();if("STATION_MANAGER".equals(user.role())&&!(isQuarter?managesHistoricalQuarterStation(employeeId,quarter,user.id()):managesHistoricalStation(employeeId,month,user.id()))&&!(isQuarter?assignments.hasAnyQuarterAssignment(employeeId,quarter,user.id()):assignments.hasAnyAssignment(employeeId,month,user.id())))continue;if("AREA_MANAGER".equals(user.role())&&!(isQuarter?managesHistoricalQuarterArea(employeeId,quarter,user.id()):managesHistoricalArea(employeeId,month,user.id()))&&!(isQuarter?assignments.hasAnyQuarterAssignment(employeeId,quarter,user.id()):assignments.hasAnyAssignment(employeeId,month,user.id())))continue;var item=new LinkedHashMap<String,Object>(employee);try{Map<String,Object> detail=isQuarter?service.quarterDetail(employeeId,quarter):service.monthlyDetail(employeeId,month);@SuppressWarnings("unchecked") List<Map<String,Object>> components=(List<Map<String,Object>>)detail.get("components");long enabled=components.stream().filter(x->Boolean.TRUE.equals(x.get("enabled"))).count();long complete=components.stream().filter(x->Boolean.TRUE.equals(x.get("enabled"))&&!"PENDING".equals(x.get("status"))).count();boolean myPending=components.stream().filter(x->Boolean.TRUE.equals(x.get("enabled"))).anyMatch(this::canCurrentUserEvaluatePending);String state=Boolean.TRUE.equals(detail.get("locked"))?"PUBLISHED":myPending?"MY_PENDING":complete==enabled?"READY":"IN_PROGRESS";item.put("status",state);item.put("completedCount",complete);item.put("enabledCount",enabled);item.put("finalScore",detail.get("finalScore"));item.put("missingItems",detail.get("missingItems"));}catch(BusinessException error){item.put("status","NO_SCHEME");item.put("completedCount",0);item.put("enabledCount",0);item.put("finalScore",null);item.put("missingItems",List.of());}
      if(status==null||status.isBlank()||status.equals(item.get("status")))result.add(item);
    }return result;
  }

  private boolean managesHistoricalQuarterStation(Long employeeId,String quarter,Long userId){
    for(Long stationId:db.queryForList("select distinct station_id from station_manager_scope where user_id=?",Long.class,userId))if(service.quarterStationApplies(employeeId,quarter,stationId))return true;
    return false;
  }

  @PutMapping("/monthly/components/{component}")
  @org.springframework.transaction.annotation.Transactional
  public ApiResponse<Void> submitComponent(@PathVariable String component, @Valid @RequestBody ComponentEvaluationRequest q) {
    submitManual(component.toUpperCase(Locale.ROOT),q.employeeId(),q.month(),q.scopeId(),q.score(),q.comment());
    return ApiResponse.ok(null);
  }

  @org.springframework.transaction.annotation.Transactional
  public void submitManual(String component, Long employeeId, YearMonth month,Long scopeId, @jakarta.validation.constraints.Digits(integer=5,fraction=2) BigDecimal score, String comment) {
    permissions.require(Permissions.EVALUATION_SUBMIT);
    if(!EvaluationAssignmentService.MANUAL_COMPONENTS.contains(component))throw new BusinessException(403,"当前角色不能提交该评分项");
    requireComponentRole(component);
    long effectiveScope=0;
    if("STATION".equals(component)){if(scopeId==null||!service.stationApplies(employeeId,month,scopeId))throw new BusinessException(400,"请选择该员工当月实际所在站点");effectiveScope=scopeId;}
    boolean explicitTask=assignments.hasTask(employeeId,month,component,effectiveScope);
    if(explicitTask){if(!assignments.isAssigned(employeeId,month,component,effectiveScope,SecurityUtils.current().id()))throw new BusinessException(403,"该评分任务未分配给当前用户");}
    else if("STATION".equals(component)){Integer managed=db.queryForObject("select count(*) from station_manager_scope where user_id=? and station_id=?",Integer.class,SecurityUtils.current().id(),scopeId);if(managed==null||managed==0)throw new BusinessException(403,"只能评价本人负责的站点");}
    else{permissions.requireEmployee(employeeId);requireComponentRelationship(component,employeeId,month,null);}
    ensureEnabled(employeeId,month,component);
    ensureWithinFullScore(employeeId,month,component,score);
    if(revisions.pending(employeeId,month)){if(!revisions.canEdit(employeeId,month,component,effectiveScope,SecurityUtils.current().id()))throw new BusinessException(409,"仅允许修改本次重开或特批的评分任务");}else ensureUnlocked(employeeId,month);
    var personal=schedules.evaluationOpportunity(employeeId,month,component,effectiveScope,SecurityUtils.current().id());
    db.update("insert into monthly_evaluation_history(evaluation_id,score,comment,submitted_at) select id,score,comment,submitted_at from monthly_evaluation where employee_id=? and period_month=? and evaluator_type=? and evaluator_user_id=? and scope_id=?",employeeId,month.atDay(1),component,SecurityUtils.current().id(),effectiveScope);
    db.update("insert into monthly_evaluation(employee_id,period_month,evaluator_type,evaluator_user_id,scope_id,score,comment) values(?,?,?,?,?,?,?) on duplicate key update score=values(score),comment=values(comment),submitted_at=now()", employeeId,month.atDay(1),component,SecurityUtils.current().id(),effectiveScope,score,comment);
    schedules.consume(personal==null?null:personal.get("id"));
    revisions.changed(Map.of(employeeId,Set.of(month)),"更新人工评价");
    if(revisions.pending(employeeId,month))service.refreshDraftIfPresent(employeeId,month);else service.ensureMonthDraft(employeeId,month);
    audit.log("SUBMIT_MONTHLY_COMPONENT","EMPLOYEE",employeeId,null,Map.of("month",month,"component",component,"scopeId",effectiveScope,"score",score,"comment",comment));
  }

  @PutMapping("/monthly/station-weights")
  @Transactional
  public ApiResponse<Void> stationWeights(@Valid @RequestBody StationWeightRequest q){requireAdmin();permissions.requireEmployee(q.employeeId());ensureUnlocked(q.employeeId(),q.month());Map<Long,BigDecimal> weights=new LinkedHashMap<>();for(var item:q.stations())if(weights.put(item.stationId(),item.weight())!=null)throw new BusinessException(400,"站点不能重复");service.replaceStationWeights(q.employeeId(),q.month(),weights,SecurityUtils.current().id());audit.log("UPDATE_MONTHLY_STATION_WEIGHTS","EMPLOYEE",q.employeeId(),null,q);return ApiResponse.ok(null);}

  @DeleteMapping("/monthly/station-weights")
  @Transactional
  public ApiResponse<Void> clearStationWeights(@RequestParam Long employeeId,@RequestParam YearMonth month){requireAdmin();permissions.requireEmployee(employeeId);ensureUnlocked(employeeId,month);service.clearStationWeights(employeeId,month);audit.log("CLEAR_MONTHLY_STATION_WEIGHTS","EMPLOYEE",employeeId,null,Map.of("month",month));return ApiResponse.ok(null);}

  @PutMapping("/monthly/overrides/{component}")
  @Transactional
  public ApiResponse<Void> override(@PathVariable String component, @Valid @RequestBody OverrideRequest q) {
    requireAdmin(); permissions.requireEmployee(q.employeeId());
    component = component.toUpperCase(Locale.ROOT);
    if (!EvaluationService.supports(component)) throw new BusinessException(400,"不支持的评分项");
    ensureEnabled(q.employeeId(),q.month(),component); ensureWithinFullScore(q.employeeId(),q.month(),component,q.score()); ensureUnlocked(q.employeeId(),q.month());
    Map<String,Object> detail = service.monthlyDetail(q.employeeId(),q.month());
    Object original = component(detail,component).get("sourceScore");
    var before = db.queryForList("select * from score_component_override where employee_id=? and period_month=? and component_type=?",q.employeeId(),q.month().atDay(1),component);
    db.update("insert into score_component_override(employee_id,period_month,component_type,original_score,override_score,reason,created_by) values(?,?,?,?,?,?,?) on duplicate key update original_score=values(original_score),override_score=values(override_score),reason=values(reason),created_by=values(created_by),updated_at=now()",q.employeeId(),q.month().atDay(1),component,original,q.score(),q.reason(),SecurityUtils.current().id());
    service.refreshDraftIfPresent(q.employeeId(),q.month());
    audit.log("OVERRIDE_SCORE_COMPONENT","EMPLOYEE",q.employeeId(),before.isEmpty()?null:before.get(0),q);
    return ApiResponse.ok(null);
  }

  @DeleteMapping("/monthly/overrides/{component}")
  @Transactional
  public ApiResponse<Void> deleteOverride(@PathVariable String component, @RequestParam Long employeeId, @RequestParam YearMonth month) {
    requireAdmin(); permissions.requireEmployee(employeeId); component=component.toUpperCase(Locale.ROOT);
    if (!EvaluationService.supports(component)) throw new BusinessException(400,"不支持的评分项");
    ensureUnlocked(employeeId,month);
    var before=db.queryForList("select * from score_component_override where employee_id=? and period_month=? and component_type=?",employeeId,month.atDay(1),component);
    if (before.isEmpty()) throw new BusinessException(404,"覆盖记录不存在");
    db.update("delete from score_component_override where id=?",before.get(0).get("id"));
    service.refreshDraftIfPresent(employeeId,month);
    audit.log("DELETE_SCORE_COMPONENT_OVERRIDE","EMPLOYEE",employeeId,before.get(0),null);
    return ApiResponse.ok(null);
  }

  @GetMapping("/monthly")
  public ApiResponse<List<Map<String,Object>>> monthly(@RequestParam Long employeeId) {
    permissions.require(Permissions.EVALUATION_VIEW); permissions.requireEmployee(employeeId);
    String publishedOnly = "EMPLOYEE".equals(SecurityUtils.current().role()) ? " and exists(select 1 from score_summary s where s.employee_id=m.employee_id and s.summary_type='MONTH' and s.period_key=date_format(m.period_month,'%Y-%m') and s.status='PUBLISHED')" : "";
    return ApiResponse.ok(db.queryForList("select m.id,m.period_month,m.evaluator_type,m.scope_id,m.score,m.comment,m.submitted_at,u.display_name evaluator_name from monthly_evaluation m join sys_user u on u.id=m.evaluator_user_id where m.employee_id=?"+publishedOnly+" order by m.period_month desc,m.evaluator_type,m.scope_id,m.evaluator_user_id",employeeId));
  }

  @PostMapping("/adjustments")
  @Transactional
  public ApiResponse<Long> adjustment(@Valid @RequestBody AdjustmentRequest q) {
    permissions.require(Permissions.EVALUATION_MANAGE);
    requireAdjustmentEditable(q.employeeId(),q.month(),null);
    BigDecimal registered=requireAdjustmentWithinCap(q.employeeId(),q.month(),null,q.type(),q.points(),q.categoryId());
    db.update("insert into score_adjustment(employee_id,period_month,period_type,period_key,adjustment_type,points,reason,evidence_file_id,category_id,created_by,source) values(?,?,'MONTH',?,?,?,?,?,?,?,'MANUAL')",q.employeeId(),q.month().atDay(1),q.month().toString(),q.type(),q.points(),q.reason(),q.evidenceFileId(),q.categoryId(),SecurityUtils.current().id());
    Long id=db.queryForObject("select last_insert_id()",Long.class); service.refreshDraftIfPresent(q.employeeId(),q.month());
    audit.log("CREATE_SCORE_ADJUSTMENT","SCORE_ADJUSTMENT",id,null,Map.of("request",q,"registeredBefore",registered)); return ApiResponse.ok(id);
  }

  @PostMapping("/summaries/generate-month") public ApiResponse<Integer> generateMonth(@RequestParam YearMonth month){permissions.require(Permissions.EVALUATION_MANAGE);return ApiResponse.ok(service.generateMonth(month));}
  @PostMapping("/summaries/generate-quarter") public ApiResponse<Integer> generateQuarter(@RequestParam int year,@RequestParam int quarter){permissions.require(Permissions.EVALUATION_MANAGE);Integer count=service.generateQuarter(year,quarter);audit.log("GENERATE_QUARTER_SUMMARIES","SCORE_SUMMARY",null,null,Map.of("year",year,"quarter",quarter,"count",count));return ApiResponse.ok(count);}

  @GetMapping("/quarter/detail")
  public ApiResponse<Map<String,Object>> quarterDetail(@RequestParam Long employeeId,@RequestParam @Pattern(regexp="[0-9]{4}-Q[1-4]") String quarter){
    permissions.require(Permissions.EVALUATION_VIEW);
    requireQuarterEmployee(employeeId,quarter);
    permissions.requireNonEmployee();
    return ApiResponse.ok(quarterDetailView(employeeId,quarter));
  }

  /**
   * 季度明细口径：已发布周期读 `score_summary.quarter_snapshot`（正式成绩不再随明细变化），
   * 重开期间同样固定展示上次发布的快照，只用 `draftExists`/`notice` 说明「以下是上次发布口径」；
   * 从未发布过的季度按实时计算。`scoreSource` 明确告诉调用方读到的是快照还是实时值。
   */
  private Map<String,Object> quarterDetailView(long employeeId,String quarter){
    Map<String,Object> snapshot=publishedQuarterSnapshot(employeeId,quarter);
    boolean draftExists=summaryDraftExists(employeeId,"QUARTER",quarter);
    if(snapshot==null){
      Map<String,Object> live=service.quarterDetail(employeeId,quarter);
      live.put("scoreSource","LIVE");live.put("draftExists",draftExists);
      return live;
    }
    Map<String,Object> detail=new LinkedHashMap<>(snapshot);
    detail.put("employeeId",employeeId);detail.put("locked",true);detail.put("period","QUARTER");detail.put("periodKey",quarter);
    detail.put("scoreSource","SNAPSHOT");detail.put("draftExists",draftExists);
    if(draftExists)detail.put("notice",DRAFT_NOTICE);
    return detail;
  }

  /**
   * 月度明细口径与季度一致：已发布周期读 `score_summary.component_snapshot` 与汇总行的加分/扣分，
   * 重开期间仍展示上次发布口径；草稿或从未发布过按实时计算，用 `scoreSource` 标记。
   */
  private Map<String,Object> monthlyDetailView(long employeeId,YearMonth month){
    Map<String,Object> row=publishedSummaryRow(employeeId,"MONTH",month.toString(),"component_snapshot");
    boolean draftExists=summaryDraftExists(employeeId,"MONTH",month.toString());
    if(row==null){
      Map<String,Object> live=service.monthlyDetail(employeeId,month);
      live.put("scoreSource","LIVE");live.put("draftExists",draftExists);
      return live;
    }
    Map<String,Object> detail=new LinkedHashMap<>();
    detail.put("employeeId",employeeId);detail.put("month",month.toString());detail.put("period","MONTH");detail.put("periodKey",month.toString());
    Map<String,Object> snapshot=parseSnapshot(row.get("snapshot"));
    detail.put("schemeId",snapshot.get("schemeId"));detail.put("schemeVersion",snapshot.get("schemeVersion"));
    detail.put("components",snapshot.getOrDefault("components",List.of()));
    detail.put("bonus",row.get("bonus"));detail.put("deduction",row.get("deduction"));
    detail.put("finalScore",row.get("final_score"));detail.put("missingItems",row.get("missing_items"));
    detail.put("locked",true);detail.put("scoreSource","SNAPSHOT");detail.put("draftExists",draftExists);
    if(draftExists)detail.put("notice",DRAFT_NOTICE);
    return detail;
  }

  /** 已发布后重开（或重新生成）会留下草稿版本：明细仍展示上次发布快照，提示语固定一句。 */
  static final String DRAFT_NOTICE="当前存在草稿，以下为上次发布口径";

  private boolean summaryDraftExists(long employeeId,String summaryType,String periodKey){
    Integer count=db.queryForObject("select count(*) from score_summary where employee_id=? and summary_type=? and period_key=? and status='DRAFT'",Integer.class,employeeId,summaryType,periodKey);
    return count!=null&&count>0;
  }

  /** 最近一次已发布汇总（含快照、加分/扣分与缺项），月度与季度共用。 */
  private Map<String,Object> publishedSummaryRow(long employeeId,String summaryType,String periodKey,String snapshotColumn){
    var rows=db.queryForList("select cast("+snapshotColumn+" as char) snapshot,bonus,deduction,final_score,missing_items,scheme_id from score_summary where employee_id=? and summary_type=? and period_key=? and status='PUBLISHED' order by version desc limit 1",employeeId,summaryType,periodKey);
    return rows.isEmpty()?null:rows.get(0);
  }

  private Map<String,Object> parseSnapshot(Object raw){
    if(raw==null)return Map.of();
    try{return json.readValue(String.valueOf(raw),new TypeReference<LinkedHashMap<String,Object>>(){});}
    catch(Exception ignored){return Map.of();}
  }

  /** 已发布季度快照：无论是否重开，正式明细都取最近一次 PUBLISHED 版本的快照。 */
  private Map<String,Object> publishedQuarterSnapshot(long employeeId,String quarter){
    Map<String,Object> row=publishedSummaryRow(employeeId,"QUARTER",quarter,"quarter_snapshot");
    return row==null?null:parseSnapshot(row.get("snapshot"));
  }

  /** 已发布汇总里的某个评分项（月度/季度共用，用于定性明细的正式口径）。 */
  private Map<String,Object> publishedComponent(long employeeId,String summaryType,String periodKey,String snapshotColumn,String code){
    Map<String,Object> row=publishedSummaryRow(employeeId,summaryType,periodKey,snapshotColumn);
    if(row==null)return null;
    Map<String,Object> snapshot=parseSnapshot(row.get("snapshot"));
    if(!(snapshot.get("components") instanceof List<?> components))return null;
    for(Object raw:components)if(raw instanceof Map<?,?> component&&code.equals(Objects.toString(component.get("code"),"")))return castMap(component);
    return null;
  }

  @PutMapping("/quarter/components/{component}")
  @Transactional
  public ApiResponse<Void> submitQuarterComponent(@PathVariable String component,@Valid @RequestBody QuarterComponentRequest q){
    submitQuarterManual(component.toUpperCase(Locale.ROOT),q.employeeId(),q.quarter(),q.scopeId(),q.score(),q.comment());
    return ApiResponse.ok(null);
  }

  private void submitQuarterManual(String code,Long employeeId,String quarter,Long requestedScopeId,BigDecimal score,String comment){
    permissions.require(Permissions.EVALUATION_SUBMIT);
    if(!EvaluationAssignmentService.MANUAL_COMPONENTS.contains(code))throw new BusinessException(400,"季度评价只支持人工评分项");
    String role=SecurityUtils.current().role();boolean admin=List.of("ADMIN","SUPER_ADMIN").contains(role);
    if(!admin)requireComponentRole(code);
    long scopeId=0L;
    if("STATION".equals(code)){if(requestedScopeId==null||!service.quarterStationApplies(employeeId,quarter,requestedScopeId))throw new BusinessException(400,"请选择该员工本季度实际所在站点");scopeId=requestedScopeId;}
    boolean explicitTask=assignments.hasQuarterTask(employeeId,quarter,code,scopeId);
    // 已生成季度评分任务时以指派名单为准（含就地补人）；未生成任务的历史季度沿用关系推导。
    if(explicitTask){if(!admin&&!assignments.isQuarterAssigned(employeeId,quarter,code,scopeId,SecurityUtils.current().id()))throw new BusinessException(403,"该季度评分任务未分配给当前用户");}
    else if("STATION".equals(code)){
      // 没有显式季度任务时回退到关系推导：必须确实是该站点负责人，避免任意站长跨站打分。
      if(!admin){
        Integer managed=db.queryForObject("select count(*) from station_manager_scope where user_id=? and station_id=?",Integer.class,SecurityUtils.current().id(),scopeId);
        if(managed==null||managed==0)throw new BusinessException(403,"只能评价本人负责的站点");
      }
    }
    else{permissions.requireEmployee(employeeId);requireComponentRelationship(code,employeeId,null,quarter);}
    service.submitQuarterComponent(employeeId,quarter,code,scopeId,score,comment,SecurityUtils.current().id());
    audit.log("SUBMIT_QUARTER_COMPONENT","EMPLOYEE",employeeId,null,Map.of("quarter",quarter,"component",code,"scopeId",scopeId,"score",score,"comment",comment));
  }

  @PostMapping("/quarter/adjustments")
  @Transactional
  public ApiResponse<Long> quarterAdjustment(@Valid @RequestBody QuarterAdjustmentRequest q){
    permissions.require(Permissions.EVALUATION_MANAGE);permissions.requireEmployee(q.employeeId());
    requireAdjustmentEditable(q.employeeId(),null,q.quarter());
    BigDecimal registered=requireAdjustmentWithinCap(q.employeeId(),null,q.quarter(),q.type(),q.points(),q.categoryId());
    db.update("insert into score_adjustment(employee_id,period_month,period_type,period_key,adjustment_type,points,reason,evidence_file_id,category_id,created_by,source) values(?,?, 'QUARTER',?,?,?,?,?,?,?,'MANUAL')",q.employeeId(),EvaluationService.quarterEnd(q.quarter()).atDay(1),q.quarter(),q.type(),q.points(),q.reason(),q.evidenceFileId(),q.categoryId(),SecurityUtils.current().id());
    Long id=db.queryForObject("select last_insert_id()",Long.class);service.refreshQuarterIfPresent(q.employeeId(),q.quarter());
    audit.log("CREATE_QUARTER_ADJUSTMENT","SCORE_ADJUSTMENT",id,null,Map.of("request",q,"registeredBefore",registered));return ApiResponse.ok(id);
  }

  /**
   * 已发布周期不允许再登记加减分：避免“登记成功但已发布成绩不重算”的假象，统一引导到「修订与重开」。
   */
  private void requireAdjustmentEditable(long employeeId,YearMonth month,String quarter){
    if(month!=null){
      db.queryForMap("select id from employee where id=? for update",employeeId);
      if(service.isLocked(employeeId,month)||revisions.pending(employeeId,month))throw new BusinessException(409,"月度结果已发布（或存在待处理修订），无法再登记加减分；如需变更请走「修订与重开」");
      return;
    }
    if(service.isQuarterLocked(employeeId,quarter))throw new BusinessException(409,"季度结果已发布，无法再登记加减分；如需变更请走「修订与重开」");
  }

  /**
   * 手工登记写入前校验：单类上限（传 categoryId 时）与本期同类合计上限，超限直接中文提示拒绝；
   * 读分时仍保留 `min(上限)` 截断作为兜底。返回写入前已登记的合计，便于审计。
   */
  private BigDecimal requireAdjustmentWithinCap(long employeeId,YearMonth month,String quarter,String type,BigDecimal points,Long categoryId){
    if(categoryId!=null){
      var rows=db.queryForList("select name,max_points from evaluation_adjustment_category where id=?",categoryId);
      if(rows.isEmpty())throw new BusinessException(400,"加减分类别不存在");
      BigDecimal max=decimal(rows.get(0).get("max_points"));
      if(max!=null&&points.compareTo(max)>0)throw new BusinessException(400,"本次 "+plain(points)+" 分超过类别「"+rows.get(0).get("name")+"」的单项上限 "+plain(max)+" 分");
    }
    Map<String,Object> scheme=quarter==null?service.schemeFor(employeeId,month):service.quarterSchemeFor(employeeId,quarter);
    String capColumn=("BONUS".equals(type))?(quarter==null?"bonus_cap":"quarter_bonus_cap"):(quarter==null?"deduction_cap":"quarter_deduction_cap");
    BigDecimal cap=decimal(scheme.get(capColumn));
    String periodKey=quarter==null?month.toString():quarter;
    BigDecimal registered=db.queryForObject("select coalesce(sum(points),0) from score_adjustment where employee_id=? and adjustment_type=? and period_type=? and period_key=?",BigDecimal.class,employeeId,type,quarter==null?"MONTH":"QUARTER",periodKey);
    BigDecimal total=registered==null?points:registered.add(points);
    if(cap!=null&&total.compareTo(cap)>0)throw new BusinessException(400,"本期"+(("BONUS".equals(type))?"加分":"扣分")+"合计不能超过上限 "+plain(cap)+" 分（已登记 "+plain(registered)+" 分，本次 "+plain(points)+" 分）；如需更高额度请先调整方案上限");
    return registered==null?BigDecimal.ZERO:registered;
  }

  /** 分值统一按两位小数展示，避免 10.00 与 10 混用。 */
  private static String plain(BigDecimal value){return value==null?"0":value.stripTrailingZeros().toPlainString();}

  @GetMapping("/summaries")
  public ApiResponse<List<Map<String,Object>>> summaries(@RequestParam Long employeeId) {
    permissions.require(Permissions.EVALUATION_VIEW); permissions.requireEmployee(employeeId);
    boolean manage=SecurityUtils.current().can(Permissions.EVALUATION_MANAGE);
    List<Map<String,Object>> rows=db.queryForList("select * from score_summary where employee_id=?"+(manage?" and status<>'REVOKED'":" and status='PUBLISHED'")+" order by generated_at desc",employeeId);
    for(Map<String,Object> row:rows){row.put("pending_revision",db.queryForObject("select count(*) from evaluation_revision_member m join evaluation_revision_group g on g.id=m.group_id where m.employee_id=? and m.period_key=? and m.summary_type=? and g.status='DRAFT'",Integer.class,employeeId,row.get("period_key"),row.get("summary_type"))>0);if("MONTH".equals(row.get("summary_type"))){performance.decorateSummary(row);parseJson(row,"component_snapshot");}else{quarterPerformance.decorateSummary(row);parseJson(row,"quarter_snapshot");}}
    return ApiResponse.ok(rows);
  }

  /** 结果中心「按场次浏览」：按周期与批次列出范围内全部员工的最新结果，未生成汇总的显示为未完成。 */
  @GetMapping("/summaries/roster")
  public ApiResponse<List<Map<String,Object>>> summaryRoster(@RequestParam @Pattern(regexp="MONTH|QUARTER") String period,@RequestParam(required=false)YearMonth month,@RequestParam(required=false) @Pattern(regexp="[0-9]{4}-Q[1-4]") String quarter,@RequestParam(required=false)Long batchId,@RequestParam(required=false)Long businessUnitId,@RequestParam(required=false)Long classId,@RequestParam(required=false)String keyword){
    permissions.require(Permissions.EVALUATION_VIEW);permissions.requireNonEmployee();
    return ApiResponse.ok(rosterRows(period,month,quarter,batchId,businessUnitId,classId,keyword));
  }

  /**
   * 结果导出（管理员 / 培训管理员，权限沿用评价管理）：与「按场次浏览」同一批人同一口径，
   * 每行先按固定顺序输出九维得分与权重，再补定性评价的 raw / 板块均值 / k / 平衡后得分与正反向标签。
   * 标签只做展示列，不参与任何算分。
   */
  @GetMapping("/summaries/roster/export")
  public void exportRoster(@RequestParam @Pattern(regexp="MONTH|QUARTER") String period,@RequestParam(required=false)YearMonth month,@RequestParam(required=false) @Pattern(regexp="[0-9]{4}-Q[1-4]") String quarter,@RequestParam(required=false)Long batchId,@RequestParam(required=false)Long businessUnitId,@RequestParam(required=false)Long classId,@RequestParam(required=false)String keyword,HttpServletResponse response)throws Exception{
    permissions.require(Permissions.EVALUATION_MANAGE);permissions.requireNonEmployee();
    String periodKey="QUARTER".equals(period)?quarter:month.toString();
    var rows=rosterRows(period,month,quarter,batchId,businessUnitId,classId,keyword);
    Map<Long,Map<String,String>> tags=qualitative.periodTagText(period,periodKey);
    List<List<String>> headers=new ArrayList<>();
    for(String title:List.of("周期","工号","姓名","批次","板块","班级","评价状态","综合分","绩效等级","缺项"))headers.add(List.of(title));
    headers.add(List.of("豁免"));
    headers.add(List.of("核定标注"));
    for(String code:EvaluationService.EVALUATION_COMPONENTS){String label=EXPORT_COMPONENT_LABELS.getOrDefault(code,code);headers.add(List.of(label+"得分"));headers.add(List.of(label+"权重(%)"));}
    for(String title:List.of("定性原始分(raw)","定性板块均值","定性调整系数k","定性平衡后得分","正向标签","反向标签"))headers.add(List.of(title));
    var data=new ArrayList<List<Object>>();
    for(var row:rows){
      var line=new ArrayList<Object>();
      Map<String,Map<String,Object>> components=new LinkedHashMap<>();
      for(Object raw:row.get("components") instanceof List<?> list?list:List.of()){
        if(raw instanceof Map<?,?> component)components.put(Objects.toString(component.get("code"),""),castMap(component));
      }
      Map<String,Object> qualitative=row.get("qualitative") instanceof Map<?,?> map?castMap(map):Map.of();
      Map<String,String> tagText=tags.getOrDefault(row.get("employeeId") instanceof Number id?id.longValue():null,Map.of());
      Collections.addAll(line,periodKey,row.get("employeeNo"),row.get("employeeName"),row.get("batchName"),row.get("businessUnitName"),row.get("className"),
        EXPORT_STATUS_LABELS.getOrDefault(String.valueOf(row.get("status")),String.valueOf(row.get("status"))),row.get("finalScore"),row.get("grade"),row.get("missingItems"));
      line.add(Boolean.TRUE.equals(row.get("waived"))?"豁免核定 "+row.get("waiverScore")+"（"+row.get("waiverReason")+"）":"");
      line.add(overrideAnnotation(components));
      for(String code:EvaluationService.EVALUATION_COMPONENTS){
        Map<String,Object> component=components.getOrDefault(code,Map.of());
        line.add(component.get("sourceScore"));line.add(component.get("weight"));
      }
      Collections.addAll(line,qualitative.get("rawScore"),qualitative.get("classAverage"),qualitative.get("adjustK"),qualitative.get("balancedScore"),
        tagText.get("POSITIVE"),tagText.get("NEGATIVE"));
      data.add(line);
    }
    response.setContentType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
    response.setHeader("Content-Disposition","attachment; filename*=UTF-8''"+URLEncoder.encode("评价结果-"+("QUARTER".equals(period)?quarter:month)+".xlsx",StandardCharsets.UTF_8));
    EasyExcel.write(response.getOutputStream()).head(headers).sheet("评价结果").doWrite(data);
  }

  private static final Map<String,String> EXPORT_COMPONENT_LABELS=Map.of("EXAM","考试成绩","TASK","任务成果","STATION","站长评价","SKILL_MENTOR","技能导师评价","TECH_MANAGER","技管老师评价","AREA_MANAGER","区域经理评价","CLASS_TEACHER","班主任评价","QUALITATIVE","定性评价","DEFENSE","答辩成绩");
  private static final Map<String,String> EXPORT_STATUS_LABELS=Map.of("NOT_STARTED","未完成","DRAFT","待发布","PUBLISHED","已发布","SUPERSEDED","历史版本","REVOKED","已作废");

  private Map<String,Object> castMap(Map<?,?> map){var item=new LinkedHashMap<String,Object>();map.forEach((key,value)->item.put(String.valueOf(key),value));return item;}

  @SuppressWarnings("unchecked")
  private List<Map<String,Object>> rosterRows(String period,YearMonth month,String quarter,Long batchId,Long businessUnitId,Long classId,String keyword){
    boolean isQuarter="QUARTER".equals(period);
    if(isQuarter&&quarter==null)throw new BusinessException(400,"请选择季度");
    if(!isQuarter&&month==null)throw new BusinessException(400,"请选择月份");
    String grade=(isQuarter
      ?"select m.grade from quarterly_performance_member m join quarterly_performance_group g on g.id=m.group_id"
      :"select m.grade from monthly_performance_member m join monthly_performance_group g on g.id=m.group_id")
      +" where m.summary_id=s.id and g.status in ('PUBLISHED','SUPERSEDED') order by g.version desc limit 1";
    String sql="select e.id employee_id,e.employee_no,e.name employee_name,b.name batch_name,bu.name business_unit_name,cls.label class_name,s.id summary_id,s.version,s.status,s.final_score,s.missing_items,s.waiver_reason,s.waiver_score,s.component_snapshot,s.quarter_snapshot,("+grade+") performance_grade from employee e left join talent_batch b on b.id=e.batch_id left join business_unit bu on bu.id=e.business_unit_id left join dictionary_item cls on cls.id=e.class_id and cls.type_code='CLASS' left join score_summary s on s.id=(select s2.id from score_summary s2 where s2.employee_id=e.id and s2.summary_type=? and s2.period_key=? and s2.status<>'REVOKED' order by (s2.status='PUBLISHED') desc,s2.version desc limit 1) where e.status='ACTIVE'";
    var args=new ArrayList<Object>();args.add(isQuarter?"QUARTER":"MONTH");args.add(isQuarter?quarter:month.toString());
    if(batchId!=null){sql+=" and e.batch_id=?";args.add(batchId);}
    if(businessUnitId!=null){sql+=" and e.business_unit_id=?";args.add(businessUnitId);}
    if(classId!=null){sql+=" and e.class_id=?";args.add(classId);}
    if(keyword!=null&&!keyword.isBlank()){sql+=" and (e.name like ? or e.employee_no like ?)";String value="%"+keyword.trim()+"%";args.add(value);args.add(value);}
    var scope=permissions.employeeFilter("e");args.addAll(scope.args());
    var result=new ArrayList<Map<String,Object>>();
    for(var row:db.queryForList(sql+scope.sql()+" order by e.employee_no,e.id",args.toArray())){
      Map<String,Object> item=new LinkedHashMap<>();
      item.put("employeeId",row.get("employee_id"));item.put("employeeNo",row.get("employee_no"));item.put("employeeName",row.get("employee_name"));
      item.put("batchName",row.get("batch_name"));item.put("businessUnitName",row.get("business_unit_name"));item.put("className",row.get("class_name"));
      item.put("summaryId",row.get("summary_id"));item.put("version",row.get("version"));
      item.put("status",row.get("summary_id")==null?"NOT_STARTED":row.get("status"));
      item.put("finalScore",row.get("final_score"));item.put("grade",row.get("performance_grade"));item.put("missingItems",row.get("missing_items"));
      // 缺项豁免：结果页与导出共用同一判定，避免「有缺项但已核定」被误读成脏数据。
      BigDecimal waiverScore=EvaluationWaiverRules.complete(row.get("missing_items"))?null:EvaluationWaiverRules.waiverScore(decimal(row.get("waiver_score")),null,row.get("status"),decimal(row.get("final_score")));
      String waiverReason=row.get("waiver_reason")==null?null:Objects.toString(row.get("waiver_reason"));
      item.put("waiverReason",waiverReason);item.put("waiverScore",waiverScore);
      item.put("waived",EvaluationWaiverRules.waived(row.get("missing_items"),waiverReason,waiverScore));
      parseJson(row,isQuarter?"quarter_snapshot":"component_snapshot");
      Object snapshot=row.get(isQuarter?"quarter_snapshot":"component_snapshot");
      item.put("components",rosterComponents(snapshot));
      item.put("qualitative",qualitativeSnapshot(snapshot));
      result.add(item);
    }
    return result;
  }

  /** 定性维度在快照里的平衡口径（raw / 板块均值 / k / 平衡后得分），供导出与明细展示复用。 */
  private Map<String,Object> qualitativeSnapshot(Object snapshot){
    if(!(snapshot instanceof Map<?,?> map)||!(map.get("components") instanceof List<?> components))return Map.of();
    for(Object raw:components){
      if(!(raw instanceof Map<?,?> component))continue;
      if(!"QUALITATIVE".equals(Objects.toString(component.get("code"),Objects.toString(component.get("componentCode"),""))))continue;
      var item=new LinkedHashMap<String,Object>();
      item.put("weight",component.get("weight"));
      item.put("rawScore",component.get("rawScore"));
      item.put("classAverage",component.get("classAverage"));
      item.put("adjustK",component.get("adjustK"));
      item.put("balancedScore",component.get("balancedScore")!=null?component.get("balancedScore"):component.get("effectiveScore"));
      item.put("sampleCount",component.get("sampleCount"));
      return item;
    }
    return Map.of();
  }

  /**
   * 快照分项统一成 `sourceScore`（推荐字段）：`effectiveScore` 保留同值只为兼容旧前端。
   * <p>历史兼容只针对 V4 及更早的快照：那批行的组件对象没有 `sourceScore` 键，只有 `effectiveScore`；
   * 判断方式就是「组件对象是否含 sourceScore 键」——键存在就严格用它的值（哪怕为空），新数据一律不兜底。
   */
  private List<Map<String,Object>> rosterComponents(Object snapshot){
    if(!(snapshot instanceof Map<?,?> map)||!(map.get("components") instanceof List<?> components))return List.of();
    var result=new ArrayList<Map<String,Object>>();
    for(Object raw:components){
      if(!(raw instanceof Map<?,?> component))continue;
      Map<String,Object> item=new LinkedHashMap<>();
      item.put("code",Objects.toString(component.get("code"),Objects.toString(component.get("componentCode"),"")));
      item.put("enabled",component.get("enabled"));
      item.put("weight",component.get("weight"));
      item.put("fullScore",component.get("fullScore")!=null?component.get("fullScore"):component.get("maxScore"));
      Object source=snapshotSourceScore(component);
      item.put("sourceScore",source);item.put("effectiveScore",source);
      item.put("overrideScore",component.get("overrideScore"));
      item.put("weightedScore",component.get("weightedScore"));
      result.add(item);
    }
    return result;
  }

  /** V4 及更早快照没有 sourceScore 键时才回退读 effectiveScore；新数据严格以 sourceScore 为准。 */
  private Object snapshotSourceScore(Map<?,?> component){
    if(component.containsKey("sourceScore"))return component.get("sourceScore");
    return component.get("effectiveScore");
  }

  /**
   * 分项人工核定标注：九维得分列仍输出来源分，核定值只在本列写明（例如「定性评价核定 66.00」），
   * 综合分与「豁免」列继续体现核定结果。
   */
  private String overrideAnnotation(Map<String,Map<String,Object>> components){
    var parts=new ArrayList<String>();
    for(String code:EvaluationService.EVALUATION_COMPONENTS){
      Map<String,Object> component=components.get(code);
      if(component==null)continue;
      BigDecimal override=decimal(component.get("overrideScore"));
      if(override==null)continue;
      BigDecimal source=decimal(component.get("sourceScore"));
      if(source!=null&&override.compareTo(source)==0)continue;
      parts.add(EXPORT_COMPONENT_LABELS.getOrDefault(code,code)+"核定 "+override.stripTrailingZeros().toPlainString());
    }
    return String.join("；",parts);
  }

  /**
   * 缺项豁免：评价管理（管理员 / 培训管理员）为草稿写明豁免原因与人工核定总分。
   * 预览与发布共用同一条判定，因此核定后季度/月度绩效的「一键预览」可以直接放行。
   */
  @PutMapping("/summaries/{id}/waiver")
  @Transactional
  public ApiResponse<Map<String,Object>> waive(@PathVariable Long id,@Valid @RequestBody WaiverRequest q){
    permissions.require(Permissions.EVALUATION_MANAGE);
    Map<String,Object> summary=db.queryForMap("select * from score_summary where id=? and status='DRAFT'",id);
    String summaryType=String.valueOf(summary.get("summary_type"));
    if(!Set.of("MONTH","QUARTER").contains(summaryType))throw new BusinessException(400,"不支持的汇总类型");
    permissions.requireEmployee(((Number)summary.get("employee_id")).longValue());
    if(EvaluationWaiverRules.complete(summary.get("missing_items")))throw new BusinessException(400,"无缺项的成绩请通过分项评分调整");
    if(EvaluationWaiverRules.defenseMissing(summary.get("missing_items")))throw new BusinessException(400,"请先发布答辩成绩，再核定缺项");
    db.update("update score_summary set waiver_reason=?,waiver_score=?,final_score=? where id=? and status='DRAFT'",q.reason().trim(),q.score(),q.score(),id);
    audit.log("WAIVE_SCORE_SUMMARY","SCORE_SUMMARY",id,summary,q);
    return ApiResponse.ok(db.queryForMap("select id,status,final_score,missing_items,waiver_reason,waiver_score from score_summary where id=?",id));
  }

  @PostMapping("/summaries/{id}/publish")
  @org.springframework.transaction.annotation.Transactional
  public ApiResponse<Void> publish(@PathVariable Long id,@RequestBody(required=false) PublishRequest q) {
    publishOne(id,q);
    // 成绩与等级一次生效：同一事务里按批次结算该周期 A/B/C；全员不齐时连同成绩整批回滚。
    settleGrades(id,q!=null&&Boolean.TRUE.equals(q.scoreOnly()),q==null?null:q.scoreOnlyReason());
    return ApiResponse.ok(null);
  }

  /**
   * 结果中心「一键发布」：按「按场次浏览」的同一批筛选条件，一次发布范围内全部草稿。
   * 逐人复用单份发布的完整链路（重算 / 版本 / 修订组 / 缺项豁免 / 答辩缺项 / ABC 绩效），
   * 已发布的人跳过不计失败；只要有一个人不可发布，整批回滚并返回「姓名（工号）：原因」清单。
   */
  @PostMapping("/summaries/publish-batch")
  @Transactional
  public ApiResponse<Map<String,Object>> publishBatch(@RequestParam @Pattern(regexp="MONTH|QUARTER") String period,@RequestParam(required=false)YearMonth month,@RequestParam(required=false) @Pattern(regexp="[0-9]{4}-Q[1-4]") String quarter,@RequestParam(required=false)Long batchId,@RequestParam(required=false)Long businessUnitId,@RequestParam(required=false)Long classId,@RequestParam(required=false)String keyword,@RequestParam(required=false)Boolean scoreOnly,@RequestParam(required=false)String scoreOnlyReason){
    permissions.require(Permissions.EVALUATION_MANAGE);permissions.requireNonEmployee();
    var drafts=new ArrayList<Map<String,Object>>();int skipped=0,notStarted=0;
    for(var row:rosterRows(period,month,quarter,batchId,businessUnitId,classId,keyword)){
      String status=Objects.toString(row.get("status"),"");
      if(row.get("summaryId")==null||"NOT_STARTED".equals(status)){notStarted++;continue;}
      if("PUBLISHED".equals(status)){skipped++;continue;}
      if("DRAFT".equals(status))drafts.add(row);
    }
    // 先逐人跑完整校验（含重算）；任何一人不可发布就整体抛错回滚，已算出的重算结果一并作废。
    var failures=new ArrayList<String>();
    for(var row:drafts){
      try{publishOne(((Number)row.get("summaryId")).longValue(),null);}
      catch(BusinessException error){failures.add(row.get("employeeName")+"（"+row.get("employeeNo")+"）："+error.getMessage());}
    }
    if(!failures.isEmpty())throw new BusinessException(400,batchBlockerMessage("人",failures));
    // 成绩全部落地后再按批次结算等级：任一批次不齐则整批回滚（成绩与等级一起不发）。
    var gradeSettlements=new ArrayList<Map<String,Object>>();
    if(!drafts.isEmpty()){
      var batches=new LinkedHashSet<Long>();
      for(var row:drafts)batches.addAll(summaryBatches(((Number)row.get("summaryId")).longValue()));
      for(long target:batches)gradeSettlements.add("QUARTER".equals(period)?settlement.settleQuarter(target,quarter,Boolean.TRUE.equals(scoreOnly),scoreOnlyReason):settlement.settleMonth(target,month,Boolean.TRUE.equals(scoreOnly),scoreOnlyReason));
    }
    Map<String,Object> result=new LinkedHashMap<>();result.put("published",drafts.size());result.put("skipped",skipped);result.put("notStarted",notStarted);result.put("gradeSettlements",gradeSettlements);
    return ApiResponse.ok(result);
  }

  /**
   * 历史期间「补算等级」：给已发布但当年没有等级的期间补出 A/B/C。
   * <p>按「培养批次 + 期间」整批结算（板块/班级/姓名筛选不参与），任一人成绩未发布则整批不补算；
   * 只补这一次指定期间，不做批量静默回填，每个批次留一条 BACKFILL_PERFORMANCE_GRADE 审计。
   */
  @PostMapping("/summaries/backfill-grades")
  @Transactional
  public ApiResponse<Map<String,Object>> backfillGrades(@RequestParam @Pattern(regexp="MONTH|QUARTER") String period,@RequestParam(required=false)YearMonth month,@RequestParam(required=false) @Pattern(regexp="[0-9]{4}-Q[1-4]") String quarter,@RequestParam(required=false)Long batchId){
    permissions.require(Permissions.EVALUATION_MANAGE);permissions.requireNonEmployee();
    if(!Set.of("ADMIN","SUPER_ADMIN").contains(SecurityUtils.current().role()))throw new BusinessException(403,"仅管理员可补算历史等级");
    boolean isQuarter="QUARTER".equals(period);
    if(isQuarter&&quarter==null)throw new BusinessException(400,"请选择季度");
    if(!isQuarter&&month==null)throw new BusinessException(400,"请选择月份");
    String periodKey=isQuarter?quarter:month.toString();
    String memberTable=isQuarter?"quarterly_performance_member":"monthly_performance_member";
    var sql=new StringBuilder("select distinct e.batch_id from score_summary s join employee e on e.id=s.employee_id where s.summary_type=? and s.period_key=? and s.status='PUBLISHED' and e.status='ACTIVE' and e.batch_id is not null and not exists (select 1 from "+memberTable+" m where m.summary_id=s.id and m.grade is not null)");
    var args=new ArrayList<Object>();args.add(isQuarter?"QUARTER":"MONTH");args.add(periodKey);
    if(batchId!=null){sql.append(" and e.batch_id=?");args.add(batchId);}
    var targets=db.queryForList(sql.append(" order by e.batch_id").toString(),Long.class,args.toArray());
    if(targets.isEmpty())throw new BusinessException(400,"所选期间没有待补算等级的已发布成绩");
    var settled=new ArrayList<Map<String,Object>>();
    for(long target:targets){
      Map<String,Object> result=isQuarter?settlement.settleQuarter(target,quarter,false,null):settlement.settleMonth(target,month,false,null);
      settled.add(result);
      audit.log("BACKFILL_PERFORMANCE_GRADE","TALENT_BATCH",target,null,Map.of("periodType",period,"period",periodKey,"participantCount",result.get("participantCount")));
    }
    Map<String,Object> response=new LinkedHashMap<>();response.put("backfilled",settled.size());response.put("gradeSettlements",settled);
    return ApiResponse.ok(response);
  }

  /** 成绩发布后在同一事务里结算该批次该周期的绩效等级（月度、季度同一口径）；无批次时返回空。 */
  private Map<String,Object> settleGrades(Long summaryId,boolean scoreOnly,String scoreOnlyReason){
    var batches=summaryBatches(summaryId);
    if(batches.isEmpty())return null;
    var summary=db.queryForMap("select summary_type,period_key from score_summary where id=?",summaryId);
    return "QUARTER".equals(String.valueOf(summary.get("summary_type")))
      ?settlement.settleQuarter(batches.get(0),String.valueOf(summary.get("period_key")),scoreOnly,scoreOnlyReason)
      :settlement.settleMonth(batches.get(0),YearMonth.parse(String.valueOf(summary.get("period_key"))),scoreOnly,scoreOnlyReason);
  }

  /** 该成绩所属员工当前的培养批次；无批次时返回空，表示不参与绩效等级结算。 */
  private List<Long> summaryBatches(Long summaryId){
    var rows=db.queryForList("select e.batch_id from score_summary s join employee e on e.id=s.employee_id where s.id=? and e.batch_id is not null",summaryId);
    return rows.stream().map(row->((Number)row.get("batch_id")).longValue()).toList();
  }

  /** 批量发布的阻断文案：首行给结论，后面按「序号. 姓名（工号）：原因」逐条列出，前端直接按行渲染。 */
  private static String batchBlockerMessage(String unit,List<String> failures){
    var message=new StringBuilder("以下 "+failures.size()+" "+unit+"不可发布，本批次整批未发布：");
    for(int index=0;index<failures.size();index++)message.append("\n").append(index+1).append(". ").append(failures.get(index));
    return message.toString();
  }

  /** 单份发布的完整链路（重算 + 校验 + 落库），批量发布逐人复用；不满足发布条件时直接抛业务异常。 */
  private void publishOne(Long id,PublishRequest q) {
    permissions.require(Permissions.EVALUATION_MANAGE);
    Map<String,Object> summary=db.queryForMap("select * from score_summary where id=? and status='DRAFT'",id);
    String summaryType=String.valueOf(summary.get("summary_type"));
    if(!Set.of("MONTH","QUARTER").contains(summaryType))throw new BusinessException(400,"不支持的汇总类型");
    permissions.requireEmployee(((Number)summary.get("employee_id")).longValue());
    db.queryForMap("select id from employee where id=? for update",summary.get("employee_id"));
    var currentVersions=db.queryForList("select version from score_summary where employee_id=? and summary_type=? and period_key=? and status='PUBLISHED' for update",summary.get("employee_id"),summary.get("summary_type"),summary.get("period_key"));
    int requestedVersion=((Number)summary.get("version")).intValue();
    if(currentVersions.stream().anyMatch(row->((Number)row.get("version")).intValue()>=requestedVersion))throw new BusinessException(409,"已有更新的正式版本，请重新生成草稿");
    if(summary.get("revision_group_id")!=null)throw new BusinessException(409,"该草稿属于关联修订组，请成组审核发布");
    if("MONTH".equals(summaryType))service.refreshDraft(id);else service.refreshQuarterDraft(id);
    summary=db.queryForMap("select * from score_summary where id=? and status='DRAFT'",id);
    String missing=Objects.toString(summary.get("missing_items"),"");
    // 请求里带了豁免信息就先落库（与单独调用豁免端点等价），再用同一判定决定能不能发布。
    if(!EvaluationWaiverRules.complete(missing)&&q!=null&&q.waiverReason()!=null&&!q.waiverReason().isBlank()&&q.overrideScore()!=null){
      db.update("update score_summary set waiver_reason=?,waiver_score=?,final_score=? where id=? and status='DRAFT'",q.waiverReason().trim(),q.overrideScore(),q.overrideScore(),id);
      summary=db.queryForMap("select * from score_summary where id=? and status='DRAFT'",id);
      missing=Objects.toString(summary.get("missing_items"),"");
    }
    String waiverReason=summary.get("waiver_reason")==null?null:Objects.toString(summary.get("waiver_reason"));
    BigDecimal waiverScore=EvaluationWaiverRules.waiverScore(decimal(summary.get("waiver_score")),decimal(summary.get("revision_override_score")),summary.get("status"),decimal(summary.get("final_score")));
    if(!EvaluationWaiverRules.publishable(missing,waiverReason,waiverScore))throw new BusinessException(400,EvaluationWaiverRules.BLOCKER);
    if(EvaluationWaiverRules.defenseMissing(missing))throw new BusinessException(400,"QUARTER".equals(summaryType)?"请先发布季度答辩成绩，再发布季度评价":"请先发布答辩成绩，再发布月度评价");
    db.update("update score_summary set status='SUPERSEDED' where employee_id=? and summary_type=? and period_key=? and status='PUBLISHED'",summary.get("employee_id"),summary.get("summary_type"),summary.get("period_key"));
    db.update("update score_summary set status='PUBLISHED',final_score=coalesce(?,final_score),published_at=now() where id=?",waiverScore,id);
    audit.log("PUBLISH_SCORE_SUMMARY","SCORE_SUMMARY",id,summary,q);
  }

  @PostMapping("/summaries/{id}/reopen")
  public ApiResponse<Long> reopen(@PathVariable Long id,@Valid @RequestBody ReopenRequest q) {
    requireAdmin();
    Map<String,Object> old=db.queryForMap("select * from score_summary where id=? and status='PUBLISHED'",id);
    String summaryType=String.valueOf(old.get("summary_type"));
    Long employeeId=((Number)old.get("employee_id")).longValue();
    Long created;
    if("QUARTER".equals(summaryType)){
      var scheme=service.schemeById(((Number)old.get("scheme_id")).longValue());
      created=service.writeQuarter(employeeId,String.valueOf(old.get("period_key")),scheme,null);
      quarterPerformance.unlockForReopen(employeeId,String.valueOf(old.get("period_key")),q.reason());
    }else if("MONTH".equals(summaryType)){
      created=service.generateMonth(employeeId,YearMonth.parse(String.valueOf(old.get("period_key"))),service.schemeById(((Number)old.get("scheme_id")).longValue()),q.reason());
    }else throw new BusinessException(400,"不支持的汇总类型");
    audit.log("REOPEN_SCORE_SUMMARY","SCORE_SUMMARY",created,old,q); return ApiResponse.ok(created);
  }

  private void ensureEnabled(Long employeeId,YearMonth month,String component){if("DEFENSE".equals(component))throw new BusinessException(400,"答辩成绩请通过答辩任务录入和修订");Map<String,Object> scheme=service.schemeFor(employeeId,month);Object value=scheme.get(component.toLowerCase(Locale.ROOT)+"_enabled");if(!(Boolean.TRUE.equals(value)||value instanceof Number n&&n.intValue()!=0))throw new BusinessException(400,"该评分项在当前方案中未启用");}
  private void validateTemplate(TemplateRequest q){validateMaxScores(List.of(q.examMaxScore(),q.taskMaxScore(),q.stationMaxScore(),maxScore(q.defenseMaxScore()),q.skillMentorMaxScore(),q.techManagerMaxScore(),q.areaManagerMaxScore(),q.classTeacherMaxScore(),q.qualitativeMaxScore()));
    // 外层：所选维度（八维 + 可选第九维定性评价）启用项权重必须合计 100%。
    QualitativeTemplateRules.validateWeights(List.of(weighted(q.examEnabled(),q.examWeight()),weighted(q.taskEnabled(),q.taskWeight()),weighted(q.stationEnabled(),q.stationWeight()),weighted(q.skillMentorEnabled(),q.skillMentorWeight()),weighted(q.techManagerEnabled(),q.techManagerWeight()),weighted(q.areaManagerEnabled(),q.areaManagerWeight()),weighted(q.classTeacherEnabled(),q.classTeacherWeight()),weighted(q.defenseEnabled(),q.defenseWeight())),q.qualitativeEnabled(),q.qualitativeWeight());
    stationMode(q.stationAggregationMode());
    // 内层：四维子权重合计 100%；未勾选定性时跳过。推送角色属于方案层配置，模板保存不校验角色。
    if(q.qualitativeEnabled())QualitativeTemplateRules.validateDimensions(dimensionsOf(q));}
  private static List<QualitativeTemplateRules.DimensionWeight> dimensionsOf(TemplateRequest q){
    return q.qualitativeDimensions().stream().map(x->new QualitativeTemplateRules.DimensionWeight(x.dimensionCode(),x.weight())).toList();
  }
  private static EvaluationRules.WeightedItem weighted(boolean enabled,BigDecimal weight){return new EvaluationRules.WeightedItem(enabled,weight==null?BigDecimal.ZERO:weight);}
  private String periodType(Object value){String type=value==null||String.valueOf(value).isBlank()?"MONTH":String.valueOf(value);if(!Set.of("MONTH","QUARTER").contains(type))throw new BusinessException(400,"不支持的模板周期");return type;}
  private String defenseScope(String periodType){return "QUARTER".equals(periodType)?"QUARTER":"MONTH";}
  private BigDecimal zero(BigDecimal value){return value==null?BigDecimal.ZERO:value;}
  /** 整场截止时刻只接受具体年月日时分：不得早于本周期开始；留空表示按本周期最后一天 23:59:59 兜底。 */
  private void validateDueAt(java.time.LocalDateTime dueAt,java.time.LocalDate periodStart){
    if(dueAt==null)return;
    if(dueAt.isBefore(periodStart.atStartOfDay()))throw new BusinessException(400,"截止时间不能早于本周期开始（"+periodStart+"）；留空则按本周期最后一天 23:59:59 兜底");
  }
  private void validateMaxScores(List<BigDecimal> values){if(values.stream().anyMatch(x->x==null||x.compareTo(BigDecimal.ZERO)<=0||x.compareTo(new BigDecimal("999.99"))>0))throw new BusinessException(400,"各评分项满分必须在0到999.99之间");}
  private void ensureWithinFullScore(Long employeeId,YearMonth month,String component,@jakarta.validation.constraints.Digits(integer=5,fraction=2) BigDecimal score){BigDecimal max=service.componentMaxScore(employeeId,month,component);if(score.compareTo(max)>0)throw new BusinessException(400,"评分不能超过该项满分 "+max.stripTrailingZeros().toPlainString());}
  private int pendingManualScores(YearMonth month){String role=SecurityUtils.current().role();if(!List.of("MENTOR","STATION_MANAGER","TRAINING_ADMIN","AREA_MANAGER").contains(role))return 0;return monthlyCandidates(month,null,null,null,"MY_PENDING").data().size();}
  private int pendingTaskReviews(){if(!SecurityUtils.current().can(Permissions.TASK_SCORE))return 0;Integer value=db.queryForObject("select count(*) from task_submission_review r join task_submission s on s.id=r.submission_id where r.reviewer_user_id=? and r.status='PENDING' and s.status='PENDING_REVIEW'",Integer.class,SecurityUtils.current().id());return value==null?0:value;}
  private int pendingExamReviews(){if(!SecurityUtils.current().can(Permissions.EXAM_MANAGE))return 0;var filter=permissions.employeeFilter("e");Integer value=db.queryForObject("select count(*) from exam_attempt a join employee e on e.id=a.employee_id where a.status='PENDING_REVIEW'"+filter.sql(),Integer.class,filter.args().toArray());return value==null?0:value;}
  private int unpublishedExamResults(){if(!SecurityUtils.current().can(Permissions.EXAM_MANAGE))return 0;var filter=permissions.employeeFilter("e");Integer value=db.queryForObject("select count(*) from exam_attempt a join employee e on e.id=a.employee_id where a.status='GRADED' and a.published=false"+filter.sql(),Integer.class,filter.args().toArray());return value==null?0:value;}
  private static BigDecimal maxScore(BigDecimal value){return value==null?new BigDecimal("100"):value;}
  private static BigDecimal decimal(Object value){return value==null?null:new BigDecimal(String.valueOf(value));}
  private static long number(Object value){return ((Number)value).longValue();}
  private String stationMode(String value){String mode=value==null||value.isBlank()?"AUTO_BY_DAYS":value;if(!Set.of("AUTO_BY_DAYS","PRIMARY_STATION").contains(mode))throw new BusinessException(400,"不支持的站点评价汇总方式");return mode;}
  private List<Map<String,Object>> sourceWeights(String table,String ownerColumn,Long ownerId,String component){var rows=db.queryForList("select source_kind sourceKind,source_id sourceId,weight from "+table+" where "+ownerColumn+"=? and component_type=? order by weight desc,source_id",ownerId,component);rows.forEach(this::withSourceCode);return rows;}
  private List<Map<String,Object>> sourceWeightDetails(String table,String ownerColumn,Long ownerId,String component){
    // 考试明细按来源取名称：历史导入考试没有 exam_plan 行，不能再用 exam_plan 单表关联。
    String nameSql="TASK".equals(component)?"(select title from challenge_task t where t.id=w.source_id)"
      :"case when w.source_kind='LEGACY' then (select x.name from legacy_exam x where x.id=w.source_id) else (select e.name from exam_plan e where e.id=w.source_id) end";
    var rows=db.queryForList("select w.source_kind sourceKind,w.source_id sourceId,w.weight,"+nameSql+" sourceName from "+table+" w where w."+ownerColumn+"=? and w.component_type=? order by w.weight desc,w.source_id",ownerId,component);
    rows.forEach(this::withSourceCode);return rows;
  }
  private Map<String,Object> withSourceCode(Map<String,Object> row){Object id=row.get("sourceId");row.put("sourceCode",id instanceof Number number?ExamSourceRef.code(Objects.toString(row.get("sourceKind"),null),number):null);return row;}
  /** 解析并校验明细权重：考试按来源（PLAN/LEGACY）分别校验存在性，任务仍只校验 challenge_task。 */
  private List<ResolvedSourceWeight> resolveSourceWeights(List<SourceWeightRequest> values,String component){
    List<ResolvedSourceWeight> result=new ArrayList<>();Set<String> codes=new HashSet<>();Map<String,BigDecimal> weights=new LinkedHashMap<>();
    for(var value:values==null?List.<SourceWeightRequest>of():values){
      ResolvedSourceWeight resolved="TASK".equals(component)?taskSourceWeight(value):examSourceWeight(value);
      String code=ExamSourceRef.code(resolved.sourceKind(),resolved.sourceId());
      if(!codes.add(code))throw new BusinessException(400,"同一任务或考试不能重复配置权重");
      weights.put(code,value.weight());result.add(resolved);
    }
    EvaluationRules.validateSourceWeights(weights);return result;
  }
  private ResolvedSourceWeight taskSourceWeight(SourceWeightRequest value){
    if(value.sourceId()==null)throw new BusinessException(400,"权重配置引用的任务或考试不存在");
    requireSourceExists("challenge_task","",value.sourceId());
    return new ResolvedSourceWeight("TASK",value.sourceId(),value.weight());
  }
  private ResolvedSourceWeight examSourceWeight(SourceWeightRequest value){
    boolean hasCode=value.sourceCode()!=null&&!value.sourceCode().isBlank();
    // 旧模板只存纯数字 id：按 exam_plan 解析，避免把既有考试权重静默改成历史导入考试。
    ExamSourceRef ref=ExamSourceRef.parse(hasCode?value.sourceCode():value.sourceId());
    if(hasCode&&value.sourceId()!=null&&!value.sourceId().equals(ref.id()))throw new BusinessException(400,"考试来源与考试 id 不一致");
    if(ExamSourceRef.LEGACY.equals(ref.kind()))requireSourceExists("legacy_exam"," and active=true",ref.id());
    else requireSourceExists("exam_plan","",ref.id());
    return new ResolvedSourceWeight(ref.kind(),ref.id(),value.weight());
  }
  private void requireSourceExists(String table,String extraCondition,Long id){Integer exists=db.queryForObject("select count(*) from "+table+" where id=?"+extraCondition,Integer.class,id);if(exists==null||exists==0)throw new BusinessException(400,"权重配置引用的任务或考试不存在");}
  private record ResolvedSourceWeight(String sourceKind,Long sourceId,BigDecimal weight){}
  private void replaceSourceWeights(String table,String ownerColumn,Long ownerId,List<SourceWeightRequest> exams,List<SourceWeightRequest> tasks){
    db.update("delete from "+table+" where "+ownerColumn+"=?",ownerId);
    for(var entry:resolveSourceWeights(exams,"EXAM"))db.update("insert into "+table+"("+ownerColumn+",component_type,source_kind,source_id,weight) values(?,'EXAM',?,?,?)",ownerId,entry.sourceKind(),entry.sourceId(),entry.weight());
    for(var entry:resolveSourceWeights(tasks,"TASK"))db.update("insert into "+table+"("+ownerColumn+",component_type,source_kind,source_id,weight) values(?,'TASK',?,?,?)",ownerId,entry.sourceKind(),entry.sourceId(),entry.weight());
  }
  /** 定性评价的模板侧与方案侧子表同名规则：<owner>_qualitative_dimension / <owner>_qualitative_role。 */
  private static final String TEMPLATE_QUALITATIVE_DIMENSION="evaluation_template_qualitative_dimension";
  private static final String SCHEME_QUALITATIVE_DIMENSION="score_scheme_qualitative_dimension";
  private static String qualitativeRoleTable(String dimensionTable){return dimensionTable.replace("_dimension","_role");}
  private List<Map<String,Object>> qualitativeDimensions(String table,String ownerColumn,Long ownerId){
    return db.queryForList("select dimension_code dimensionCode,label,weight,sort_order sortOrder from "+table+" where "+ownerColumn+"=? order by sort_order,dimension_code",ownerId);
  }
  private List<Map<String,Object>> qualitativeRoles(String table,String ownerColumn,Long ownerId){
    return db.queryForList("select role_code roleCode,tag_enabled tagEnabled,sort_order sortOrder from "+table+" where "+ownerColumn+"=? order by sort_order,role_code",ownerId);
  }
  private void putQualitativeConfig(Map<String,Object> row,String dimensionTable,String ownerColumn,Long ownerId){
    row.put("qualitativeDimensions",qualitativeDimensions(dimensionTable,ownerColumn,ownerId));
    row.put("qualitativeRoles",qualitativeRoles(qualitativeRoleTable(dimensionTable),ownerColumn,ownerId));
  }
  /** 方案复制成草稿：方案侧定性子表整表复制（模板侧已不承载这些配置）。 */
  private void copySchemeQualitativeConfig(Long sourceId,Long targetId){
    db.update("insert into "+SCHEME_QUALITATIVE_DIMENSION+"(scheme_id,dimension_code,label,weight,sort_order) select ?,dimension_code,label,weight,sort_order from "+SCHEME_QUALITATIVE_DIMENSION+" where scheme_id=?",targetId,sourceId);
    String roleTable=qualitativeRoleTable(SCHEME_QUALITATIVE_DIMENSION);
    db.update("insert into "+roleTable+"(scheme_id,role_code,tag_enabled,sort_order) select ?,role_code,tag_enabled,sort_order from "+roleTable+" where scheme_id=?",targetId,sourceId);
  }
  /** 整体覆盖写入：勾选定性评价时写四维子权重与角色能力，未勾选时清空子表（"未勾选必须留空"）。 */
  private void replaceQualitativeConfig(String dimensionTable,String ownerColumn,Long ownerId,List<QualitativeDimensionRequest> dimensions,List<QualitativeRoleRequest> roles){
    String roleTable=qualitativeRoleTable(dimensionTable);
    db.update("delete from "+dimensionTable+" where "+ownerColumn+"=?",ownerId);
    db.update("delete from "+roleTable+" where "+ownerColumn+"=?",ownerId);
    int order=0;
    for(QualitativeDimensionRequest item:dimensions==null?List.<QualitativeDimensionRequest>of():dimensions){
      String code=QualitativeTemplateRules.normalizeDimensionCode(item.dimensionCode());
      String label=item.label()==null||item.label().isBlank()?QualitativeTemplateRules.dimensionLabel(code):item.label().trim();
      db.update("insert into "+dimensionTable+"("+ownerColumn+",dimension_code,label,weight,sort_order) values(?,?,?,?,?)",ownerId,code,label,item.weight()==null?BigDecimal.ZERO:item.weight(),order++);
    }
    order=0;
    for(QualitativeRoleRequest item:roles==null?List.<QualitativeRoleRequest>of():roles)
      db.update("insert into "+roleTable+"("+ownerColumn+",role_code,tag_enabled,sort_order) values(?,?,?,?)",ownerId,QualitativeTemplateRules.normalizeRoleCode(item.roleCode()),Boolean.TRUE.equals(item.tagEnabled()),order++);
  }
  private boolean managesHistoricalStation(Long employeeId,YearMonth month,Long userId){for(var period:service.stationPeriods(employeeId,month)){Integer count=db.queryForObject("select count(*) from station_manager_scope where station_id=? and user_id=?",Integer.class,period.stationId(),userId);if(count!=null&&count>0)return true;}return false;}
  /** 区域经理数据范围：管辖范围覆盖员工当期（或当季任一在站）站点即可查看与评分。 */
  private boolean managesHistoricalArea(Long employeeId,YearMonth month,Long userId){for(var period:service.stationPeriods(employeeId,month)){Integer count=db.queryForObject("select count(*) from area_manager_scope where station_id=? and user_id=?",Integer.class,period.stationId(),userId);if(count!=null&&count>0)return true;}return false;}
  private boolean managesHistoricalQuarterArea(Long employeeId,String quarter,Long userId){for(Long stationId:db.queryForList("select distinct station_id from area_manager_scope where user_id=?",Long.class,userId))if(service.quarterStationApplies(employeeId,quarter,stationId))return true;return false;}
  /** 评分项 → 允许提交的角色（多角色账号按当前生效角色判断）。 */
  private static final Map<String,Set<String>> COMPONENT_ROLES=Map.of(
    "SKILL_MENTOR",Set.of("MENTOR"),"TECH_MANAGER",Set.of("MENTOR"),
    "STATION",Set.of("STATION_MANAGER"),"AREA_MANAGER",Set.of("AREA_MANAGER"),"CLASS_TEACHER",Set.of("TRAINING_ADMIN"));
  private void requireComponentRole(String component){Set<String> roles=COMPONENT_ROLES.get(component);if(roles==null||!roles.contains(SecurityUtils.current().role()))throw new BusinessException(403,"当前角色不能提交该评分项");}
  /** 技能导师/技管老师/区域经理必须与员工存在对应关系；评分任务显式指派时以任务名单为准。 */
  private void requireComponentRelationship(String component,Long employeeId,YearMonth month,String quarter){
    long userId=SecurityUtils.current().id();
    switch(component){
      case "SKILL_MENTOR"->requireEmployeeField(employeeId,"skill_mentor_user_id",userId);
      case "TECH_MANAGER"->requireEmployeeField(employeeId,"mentor_user_id",userId);
      case "AREA_MANAGER"->{
        boolean allowed=quarter!=null?managesHistoricalQuarterArea(employeeId,quarter,userId):managesHistoricalArea(employeeId,month,userId);
        if(!allowed)throw new BusinessException(403,"只能评价本人管辖站点的员工");
      }
      case "CLASS_TEACHER"->{
        if(!service.classTeacherReviewers(employeeId).containsKey(userId))throw new BusinessException(403,"只能评价本人带班班级的员工");
      }
      default->{}
    }
  }
  private void requireEmployeeField(Long employeeId,String field,long userId){Long owner=db.queryForObject("select "+field+" from employee where id=?",Long.class,employeeId);if(owner==null||owner!=userId)throw new BusinessException(403,"该评分项未指派给当前用户");}
  private void requireEvaluationEmployee(Long employeeId,YearMonth month){if(assignments.hasAnyAssignment(employeeId,month,SecurityUtils.current().id()))return;if("STATION_MANAGER".equals(SecurityUtils.current().role())){if(!managesHistoricalStation(employeeId,month,SecurityUtils.current().id()))throw new BusinessException(403,"无权访问该员工当月站点评价");}else permissions.requireEmployee(employeeId);}
  private void requireQuarterEmployee(Long employeeId,String quarter){if(assignments.hasAnyQuarterAssignment(employeeId,quarter,SecurityUtils.current().id()))return;if("STATION_MANAGER".equals(SecurityUtils.current().role())){if(!managesHistoricalQuarterStation(employeeId,quarter,SecurityUtils.current().id()))throw new BusinessException(403,"无权访问该员工本季度站点评价");}else permissions.requireEmployee(employeeId);}
  @SuppressWarnings("unchecked") private boolean canCurrentUserEvaluatePending(Map<String,Object> component){boolean personal=Boolean.TRUE.equals(component.get("personalOpportunity"));if(!"PENDING".equals(component.get("status"))&&!personal)return false;String code=Objects.toString(component.get("code"),"");Object raw=component.get("breakdown");List<?> entries=raw instanceof List<?> list?list:List.of();if("TRAINING".equals(code)){if(Boolean.TRUE.equals(component.get("canEvaluate")))return true;return "TRAINING_ADMIN".equals(SecurityUtils.current().role())&&numberOrZero(component.get("requiredCount"))==1&&entries.isEmpty();}return entries.stream().filter(Map.class::isInstance).map(x->(Map<String,Object>)x).anyMatch(x->Boolean.TRUE.equals(x.get("canEvaluate"))&&(personal||"PENDING".equals(x.get("status")))&&!alreadySubmittedByCurrentUser(x));}
  /** 站位维度的一组评分为“站点行 + 站内各评分人”，站长本人已提交时不再算作自己的待办（整体仍可按未完成统计）。 */
  @SuppressWarnings("unchecked") private boolean alreadySubmittedByCurrentUser(Map<String,Object> entry){Object raw=entry.get("evaluations");if(!(raw instanceof List<?> evaluations))return false;long current=SecurityUtils.current().id();return evaluations.stream().filter(Map.class::isInstance).map(x->(Map<String,Object>)x).anyMatch(x->numberOrZero(x.get("evaluatorId"))==current&&x.get("score")!=null);}
  private long numberOrZero(Object value){return value instanceof Number number?number.longValue():0;}
  private static String blankToNull(String value){return value==null||value.isBlank()?null:value.trim();}
  private void ensureUnlocked(Long employeeId,YearMonth month){db.queryForMap("select id from employee where id=? for update",employeeId);if(service.isLocked(employeeId,month)||revisions.pending(employeeId,month))throw new BusinessException(409,"月度评价已发布，请由管理员重开后修改");}
  private void requireEightDimension(Map<String,Object> row,String label){Object value=row.get("dimension_version");if(value!=null&&((Number)value).intValue()<2)throw new BusinessException(400,"该"+label+"为旧六维口径；评价已统一为八维，请新建八维"+label+"后重新应用");}
  private void requireEightDimensionScheme(Map<String,Object> scheme){Object value=scheme.get("dimension_version");if(value!=null&&((Number)value).intValue()<2)throw new BusinessException(400,"该方案为旧六维口径，不再支持发布；评价已统一为八维，请通过八维模板重新生成方案");}
  private void requireAdmin(){if(!List.of("ADMIN","SUPER_ADMIN").contains(SecurityUtils.current().role()))throw new BusinessException(403,"仅管理员可执行此操作");}
  @SuppressWarnings("unchecked") private Map<String,Object> component(Map<String,Object> detail,String code){return ((List<Map<String,Object>>)detail.get("components")).stream().filter(x->code.equals(x.get("code"))).findFirst().orElseThrow();}
  private void parseJson(Map<String,Object> row,String key){Object raw=row.get(key);if(raw instanceof String s){try{row.put(key,json.readValue(s,new TypeReference<Map<String,Object>>(){}));}catch(Exception ignored){}}}
}
