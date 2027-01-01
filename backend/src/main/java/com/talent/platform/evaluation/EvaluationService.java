package com.talent.platform.evaluation;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.talent.platform.common.BusinessException;
import com.talent.platform.security.SecurityUtils;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.*;

@Service
public class EvaluationService {
  /** 八维评分项：考试成绩、任务成果、站长评价、技能导师评价、技管老师评价、区域经理评价、班主任评价、答辩成绩。 */
  public static final List<String> BASE_COMPONENTS = List.of("EXAM", "TASK", "STATION", "SKILL_MENTOR", "TECH_MANAGER", "AREA_MANAGER", "CLASS_TEACHER", "DEFENSE");
  /** 九维口径：定性评价（QUALITATIVE）位于班主任评价之后、答辩成绩之前，只有方案开启 qualitative_enabled 时才参与算分。 */
  public static final List<String> EVALUATION_COMPONENTS = List.of("EXAM", "TASK", "STATION", "SKILL_MENTOR", "TECH_MANAGER", "AREA_MANAGER", "CLASS_TEACHER", "QUALITATIVE", "DEFENSE");
  private static final Set<String> AUTO_COMPONENTS = Set.of("EXAM", "TASK", "DEFENSE");
  private final JdbcTemplate db;
  private final ObjectMapper json;

  public EvaluationService(JdbcTemplate db, ObjectMapper json) { this.db = db; this.json = json; }

  public Map<String,Object> monthlyDetail(Long employeeId, YearMonth month) {
    return calculate(employeeId, month, schemeFor(employeeId, month)).detail();
  }

  public boolean isLocked(Long employeeId, YearMonth month) {
    var rows = db.queryForList("select status from score_summary where employee_id=? and summary_type='MONTH' and period_key=? order by version desc limit 1", employeeId, month.toString());
    return !rows.isEmpty() && "PUBLISHED".equals(String.valueOf(rows.get(0).get("status")));
  }

  @Transactional
  public int generateMonth(YearMonth month) { return generateMonth(month, null); }

  @Transactional
  public int generateMonth(YearMonth month, Long batchId) {
    var employees = batchId == null
      ? db.queryForList("select id from employee where status='ACTIVE' and batch_id is not null")
      : db.queryForList("select id from employee where status='ACTIVE' and batch_id=?", batchId);
    int count = 0;
    for (var employee : employees) {
      Long id = number(employee.get("id")).longValue();
      if (isLocked(id, month)) continue;
      try { writeMonthly(id, month, schemeFor(id, month), null); count++; }
      catch (BusinessException ignored) { /* 未配置适用方案的员工不生成 */ }
    }
    return count;
  }

  /** 首次录入评分或方案发布后自动补齐当期草稿；已有草稿只刷新，已发布不重复创建。 */
  @Transactional
  public void ensureMonthDraft(Long employeeId, YearMonth month) {
    if (!db.queryForList("select id from score_summary where employee_id=? and summary_type='MONTH' and period_key=? and status='DRAFT'", employeeId, month.toString()).isEmpty()) {
      refreshDraftIfPresent(employeeId, month); return;
    }
    if (isLocked(employeeId, month)) return;
    try { writeMonthly(employeeId, month, schemeFor(employeeId, month), null); }
    catch (BusinessException ignored) { /* 没有可用方案时不打断评分 */ }
  }

  @Transactional
  public Long generateMonth(Long employeeId, YearMonth month, Map<String,Object> scheme, String reopenReason) {
    return writeMonthly(employeeId, month, scheme, reopenReason);
  }

  @Transactional
  public void refreshDraftIfPresent(Long employeeId, YearMonth month) {
    var rows = db.queryForList("select id,scheme_id from score_summary where employee_id=? and summary_type='MONTH' and period_key=? and status='DRAFT' order by version desc limit 1", employeeId, month.toString());
    if (rows.isEmpty()) return;
    Map<String,Object> row = rows.get(0);
    updateMonthly(number(row.get("id")).longValue(), calculate(employeeId, month, requireEightDimensionSchemeById(number(row.get("scheme_id")).longValue())));
  }

  @Transactional
  public Map<String,Object> refreshDraft(Long summaryId) {
    var row = db.queryForMap("select employee_id,period_key,scheme_id from score_summary where id=? and summary_type='MONTH' and status='DRAFT'", summaryId);
    Long employeeId = number(row.get("employee_id")).longValue();
    MonthlyCalculation calculation = calculate(employeeId, YearMonth.parse(String.valueOf(row.get("period_key"))), requireEightDimensionSchemeById(number(row.get("scheme_id")).longValue()));
    updateMonthly(summaryId, calculation);
    return calculation.detail();
  }

  @Transactional
  public int generateQuarter(int year,int quarter){return generateQuarter(year,quarter,null);}

  @Transactional
  public int generateQuarter(int year,int quarter,Long batchId){
    if(quarter<1||quarter>4)throw new BusinessException(400,"季度必须为1到4");
    String key=year+"-Q"+quarter;int count=0;
    var employees=batchId==null?db.queryForList("select id from employee where status='ACTIVE' and batch_id is not null"):db.queryForList("select id from employee where status='ACTIVE' and batch_id=?",batchId);
    for(var employee:employees){
      Long id=number(employee.get("id")).longValue();
      if(isQuarterLocked(id,key))continue;
      try{writeQuarter(id,key,quarterSchemeFor(id,key),null);count++;}catch(BusinessException ignored){/* 缺方案保留待配置 */}
    }return count;
  }

  public static YearMonth quarterStart(String key){
    if(key==null||!key.matches("[0-9]{4}-Q[1-4]"))throw new BusinessException(400,"季度格式应为2026-Q1至Q4");
    return YearMonth.of(Integer.parseInt(key.substring(0,4)),(Integer.parseInt(key.substring(6))-1)*3+1);
  }

  public static String quarterKey(YearMonth month){return month.getYear()+"-Q"+((month.getMonthValue()-1)/3+1);}

  public static YearMonth quarterEnd(String key){return quarterStart(key).plusMonths(2);}

  public boolean isQuarterLocked(Long employeeId,String key){
    var rows=db.queryForList("select status from score_summary where employee_id=? and summary_type='QUARTER' and period_key=? order by version desc limit 1",employeeId,key);
    return !rows.isEmpty()&&"PUBLISHED".equals(String.valueOf(rows.get(0).get("status")));
  }

  public Map<String,Object> quarterSchemeFor(Long employee,String key){
    quarterStart(key);
    var old=db.queryForList("select scheme_id from score_summary where employee_id=? and summary_type='QUARTER' and period_key=? and status='PUBLISHED' and scheme_id is not null order by version desc limit 1",employee,key);
    if(!old.isEmpty())return schemeById(number(old.get(0).get("scheme_id")).longValue());
    Long batchId=db.queryForObject("select batch_id from employee where id=?",Long.class,employee);
    if(batchId==null)throw new BusinessException(400,"员工未绑定培养批次");
    // 与月度同口径：板块方案优先，其次回退到不限板块的历史方案。
    var rows=db.queryForList("select s.*,t.name template_name from score_scheme s left join evaluation_template t on t.id=s.template_id where s.batch_id=? and s.period_type='QUARTER' and s.status in ('PUBLISHED','RETIRED') and s.effective_month<=? and s.dimension_version>=2 and (s.business_unit_id is null or s.business_unit_id=(select business_unit_id from employee where id=?)) order by (s.business_unit_id is not null) desc, s.effective_month desc,s.version desc limit 1",batchId,quarterStart(key).atDay(1),employee);
    if(rows.isEmpty())throw new BusinessException(400,"该季度没有已发布的季度评分方案");
    return rows.get(0);
  }

  public Map<String,Object> quarterDetail(Long employeeId,String key){return calculateQuarter(employeeId,key,quarterSchemeFor(employeeId,key),null).detail();}

  public record QuarterCalculation(Long schemeId,Map<String,Object> detail,Map<String,BigDecimal> scores,BigDecimal bonus,BigDecimal deduction,BigDecimal finalScore,BigDecimal defenseScore,List<String> missing,String snapshot){}

  /** 季度独立算分：季度方案各评分项 + 季度答辩 + 季度加减分，不合成三个月度结果。 */
  public QuarterCalculation calculateQuarter(Long employee,String key,Map<String,Object> scheme,Long group){
    YearMonth start=quarterStart(key),end=quarterEnd(key);
    LocalDate from=start.atDay(1),to=end.atEndOfMonth();
    boolean defenseEnabled=bool(scheme.get("defense_enabled"));
    SourceAggregate exam=examAggregate(employee,scheme,null);
    SourceAggregate task=taskAggregate(employee,scheme,null);
    Map<String,Object> defense=defenseEnabled?quarterDefense(employee,key):null;
    Map<String,List<Map<String,Object>>> manual=quarterScores(employee,key);
    StationAggregate station=quarterStationAggregate(employee,key,start,end,manual.getOrDefault("STATION",List.of()));
    // 技能导师与技管老师分别取员工档案字段；区域经理按整季在站站点的管辖范围指派；班主任按员工班级绑定的培训管理员平均。
    ManualAggregate skillMentor=quarterPersonAggregate(employee,key,"SKILL_MENTOR","skill_mentor_user_id","技能导师",manual.getOrDefault("SKILL_MENTOR",List.of()));
    ManualAggregate techManager=quarterPersonAggregate(employee,key,"TECH_MANAGER","mentor_user_id","技管老师",manual.getOrDefault("TECH_MANAGER",List.of()));
    ManualAggregate areaManager=quarterAreaManagerAggregate(employee,key,manual.getOrDefault("AREA_MANAGER",List.of()),quarterStationIds(employee,key));
    ManualAggregate classTeacher=quarterClassTeacherAggregate(employee,key,manual.getOrDefault("CLASS_TEACHER",List.of()));
    Map<String,BigDecimal> sourceScores=new LinkedHashMap<>();
    sourceScores.put("EXAM",exam.score());sourceScores.put("TASK",task.score());
    sourceScores.put("STATION",station.score());
    sourceScores.put("SKILL_MENTOR",skillMentor.score());sourceScores.put("TECH_MANAGER",techManager.score());sourceScores.put("AREA_MANAGER",areaManager.score());
    sourceScores.put("CLASS_TEACHER",classTeacher.score());
    sourceScores.put("DEFENSE",defense==null?null:decimal(defense,"score").multiply(maxScore(scheme,"DEFENSE")).divide(decimal(defense,"full_score"),8,RoundingMode.HALF_UP));
    // 季度定性评价独立取数：只读本季度 task_type='QUARTER' 的提交，不复用任何月度结果。
    QualitativeScoreService.PeriodScore qualitative=bool(scheme.get("qualitative_enabled"))?QualitativeScoreService.periodScores(db,"QUARTER",key).get(employee):null;
    BigDecimal qualitativeScore=qualitative==null?null:QualitativeScoreService.balanceFinal(qualitative.raw(),qualitative.classAverage(),decimal(scheme,"qualitative_adjust_k"));
    sourceScores.put("QUALITATIVE",qualitativeScore);
    List<Map<String,Object>> components=new ArrayList<>();List<String> missing=new ArrayList<>();
    List<EvaluationRules.WeightedScore> weighted=new ArrayList<>();Map<String,BigDecimal> effectiveScores=new LinkedHashMap<>();
    for(ComponentScore component:componentScores(componentsOf(scheme),scheme,sourceScores,missing)){
      String code=component.code();BigDecimal source=component.score();
      weighted.add(new EvaluationRules.WeightedScore(component.enabled(),component.weight(),component.normalized()));
      effectiveScores.put(code,source);
      var item=new LinkedHashMap<String,Object>();
      item.put("code",code);item.put("enabled",component.enabled());item.put("weight",component.weight());item.put("fullScore",component.fullScore());
      item.put("sourceType",AUTO_COMPONENTS.contains(code)?"AUTO":"MANUAL");item.put("sourceScore",source);item.put("effectiveScore",source);item.put("normalizedScore",component.normalized()==null?null:component.normalized().setScale(2,RoundingMode.HALF_UP));
      item.put("weightedScore",component.contribution()==null?null:component.contribution().setScale(2,RoundingMode.HALF_UP));
      item.put("status",!component.enabled()?"DISABLED":source==null?"PENDING":"SUBMITTED");
      if("EXAM".equals(code)){
        item.put("breakdown",exam.items());
        // 维度启用但方案一场考试都没选：不静默按 0 分处理，明确给出缺项原因。
        if(!exam.configured())item.put("missingReason","方案未选择考试场次，考试成绩不计入综合分");
      }
      if("TASK".equals(code)){
        item.put("breakdown",task.items());
        // 维度启用但方案一个任务都没选：不静默按 0 分处理，明确给出缺项原因。
        if(!task.configured())item.put("missingReason","方案未选择任务成果，任务成绩不计入综合分");
      }
      if("DEFENSE".equals(code)){
        item.put("breakdown",defense==null?List.of():List.of(quarterDefenseItem(defense)));
        if(defense==null)item.put("missingReason","本季度答辩成绩尚未发布");
      }
      ManualAggregate manualAggregate=switch(code){case "SKILL_MENTOR"->skillMentor;case "TECH_MANAGER"->techManager;case "AREA_MANAGER"->areaManager;case "CLASS_TEACHER"->classTeacher;default->null;};
      if("STATION".equals(code)){item.put("breakdown",station.entries());item.put("submittedCount",station.submitted());item.put("requiredCount",station.required());}
      if(manualAggregate!=null){
        item.put("breakdown",manualAggregate.entries());item.put("submittedCount",manualAggregate.submitted());item.put("requiredCount",manualAggregate.required());
        String names=manualAggregate.entries().stream().map(x->Objects.toString(x.get("evaluatorName"),"")).filter(x->!x.isBlank()).distinct().collect(java.util.stream.Collectors.joining("、"));
        if(!names.isBlank())item.put("evaluatorName",names);
      }
      if("QUALITATIVE".equals(code))putQualitativeDetail(item,qualitative,qualitativeScore,scheme);
      components.add(item);
    }
    BigDecimal bonusCap=cap(scheme,"quarter_bonus_cap"),deductionCap=cap(scheme,"quarter_deduction_cap");
    BigDecimal bonus=sumQuarterAdjustment(employee,key,"BONUS").min(bonusCap);
    BigDecimal deduction=sumQuarterAdjustment(employee,key,"DEDUCTION").min(deductionCap);
    BigDecimal finalScore=EvaluationRules.finalScore(weighted,bonus,deduction);
    var snapshot=new LinkedHashMap<String,Object>();
    snapshot.put("quarter",key);snapshot.put("quarterStart",from.toString());snapshot.put("quarterEnd",to.toString());
    snapshot.put("schemeId",scheme.get("id"));snapshot.put("schemeVersion",scheme.get("version"));snapshot.put("templateId",scheme.get("template_id"));snapshot.put("templateName",scheme.get("template_name"));
    snapshot.put("components",components);snapshot.put("bonus",bonus);snapshot.put("deduction",deduction);snapshot.put("bonusCap",bonusCap);snapshot.put("deductionCap",deductionCap);
    snapshot.put("adjustments",quarterAdjustments(employee,key));snapshot.put("finalScore",finalScore);snapshot.put("missingItems",missing);
    var detail=new LinkedHashMap<String,Object>(snapshot);
    detail.put("employeeId",employee);detail.put("locked",isQuarterLocked(employee,key));
    detail.put("period","QUARTER");detail.put("periodKey",key);
    return new QuarterCalculation(number(scheme.get("id")).longValue(),detail,effectiveScores,bonus,deduction,finalScore,sourceScores.get("DEFENSE"),missing,toJson(snapshot));
  }

  public Long writeQuarter(Long employee,String key,Map<String,Object> scheme,Long group){
    requireEightDimensionScheme(scheme);
    var value=calculateQuarter(employee,key,scheme,group);
    var draft=db.queryForList("select id from score_summary where employee_id=? and summary_type='QUARTER' and period_key=? and status='DRAFT' order by version desc limit 1",employee,key);Long id;
    if(draft.isEmpty()){
      int version=nextOrDraftVersion(employee,"QUARTER",key);
      db.update("insert into score_summary(employee_id,summary_type,period_key,version,scheme_id,revision_group_id) values(?,'QUARTER',?,?,?,?)",employee,key,version,scheme.get("id"),group);id=db.queryForObject("select last_insert_id()",Long.class);
    }else id=number(draft.get(0).get("id")).longValue();
    updateQuarter(id,scheme,value,group);return id;
  }
  private void updateQuarter(Long id,Map<String,Object> scheme,QuarterCalculation value,Long group){
    Map<String,BigDecimal> scores=value.scores();
    db.update("update score_summary set scheme_id=?,exam_score=?,task_score=?,mentor_score=?,station_score=?,training_score=?,skill_mentor_score=?,tech_manager_score=?,area_manager_score=?,class_teacher_score=?,qualitative_score=?,defense_score=?,bonus=?,deduction=?,final_score=coalesce(revision_override_score,?),missing_items=?,quarter_snapshot=cast(? as json),revision_group_id=?,generated_at=now() where id=? and status='DRAFT'",scheme.get("id"),scores.get("EXAM"),scores.get("TASK"),scores.get("MENTOR"),scores.get("STATION"),scores.get("TRAINING"),scores.get("SKILL_MENTOR"),scores.get("TECH_MANAGER"),scores.get("AREA_MANAGER"),scores.get("CLASS_TEACHER"),scores.get("QUALITATIVE"),value.defenseScore(),value.bonus(),value.deduction(),value.finalScore(),String.join(",",value.missing()),value.snapshot(),group,id);
  }
  @Transactional public void refreshQuarterDraft(Long id){
    var row=db.queryForMap("select * from score_summary where id=? and summary_type='QUARTER' and status='DRAFT'",id);var scheme=requireEightDimensionSchemeById(number(row.get("scheme_id")).longValue());Long group=row.get("revision_group_id")==null?null:number(row.get("revision_group_id")).longValue();
    updateQuarter(id,scheme,calculateQuarter(number(row.get("employee_id")).longValue(),row.get("period_key").toString(),scheme,group),group);
  }
  @Transactional public void refreshQuarterIfPresent(Long employee,String key){for(Long id:db.queryForList("select id from score_summary where employee_id=? and summary_type='QUARTER' and period_key=? and status='DRAFT'",Long.class,employee,key))refreshQuarterDraft(id);}

  /** 首次录入季度评分或季度方案发布后自动补齐季度草稿；已发布季度不重复创建。 */
  @Transactional public void ensureQuarterDraft(Long employee,String key){
    var drafts=db.queryForList("select id from score_summary where employee_id=? and summary_type='QUARTER' and period_key=? and status='DRAFT'",Long.class,employee,key);
    if(!drafts.isEmpty()){refreshQuarterDraft(drafts.get(0));return;}
    if(isQuarterLocked(employee,key))return;
    try{writeQuarter(employee,key,quarterSchemeFor(employee,key),null);}catch(BusinessException ignored){/* 没有季度方案时不打断评分 */}
  }

  @Transactional
  public void submitQuarterComponent(Long employeeId,String key,String component,Long scopeId,BigDecimal score,String comment,Long evaluatorId){
    quarterStart(key);
    Map<String,Object> scheme=quarterSchemeFor(employeeId,key);
    if(!bool(scheme.get(component.toLowerCase(Locale.ROOT)+"_enabled")))throw new BusinessException(400,"该评分项在当前季度方案中未启用");
    BigDecimal max=maxScore(scheme,component);
    if(score.compareTo(max)>0)throw new BusinessException(400,"评分不能超过该项满分 "+max.stripTrailingZeros().toPlainString());
    if(isQuarterLocked(employeeId,key))throw new BusinessException(409,"季度评价已发布，请由管理员重开后修改");
    db.update("insert into quarter_evaluation(employee_id,period_key,evaluator_type,evaluator_user_id,scope_id,score,comment) values(?,?,?,?,?,?,?) on duplicate key update score=values(score),comment=values(comment),submitted_at=now()",employeeId,key,component,evaluatorId,scopeId==null?0L:scopeId,score,comment);
    ensureQuarterDraft(employeeId,key);
  }

  public Map<String,Object> schemeFor(Long employeeId, YearMonth month) {
    var published=db.queryForList("select scheme_id from score_summary where employee_id=? and summary_type='MONTH' and period_key=? and status='PUBLISHED' and scheme_id is not null order by version desc limit 1",employeeId,month.toString());
    if(!published.isEmpty())return schemeById(((Number)published.get(0).get("scheme_id")).longValue());
    Long batchId = db.queryForObject("select batch_id from employee where id=?", Long.class, employeeId);
    if (batchId == null) throw new BusinessException(400, "员工未绑定培养批次");
    // 板块方案优先：同批次同期间可能存在城轨 / 机车两个板块各一份方案，按员工所属板块取自己那份；
    // 没有板块方案时回退到 business_unit_id 为空的历史方案（不限板块）。
    var rows = db.queryForList("select s.*,t.name template_name from score_scheme s left join evaluation_template t on t.id=s.template_id where s.batch_id=? and s.period_type='MONTH' and s.status in ('PUBLISHED','RETIRED') and s.effective_month<=? and s.dimension_version>=2 and (s.business_unit_id is null or s.business_unit_id=(select business_unit_id from employee where id=?)) order by (s.business_unit_id is not null) desc, s.effective_month desc, s.version desc limit 1", batchId, month.atDay(1), employeeId);
    if (rows.isEmpty()) throw new BusinessException(400, "该月份没有已发布的评分方案");
    return rows.get(0);
  }

  public Map<String,Object> schemeById(Long id) { return db.queryForMap("select s.*,t.name template_name from score_scheme s left join evaluation_template t on t.id=s.template_id where s.id=?", id); }

  /** 维度清单按 `<code>_enabled` 约定取：定性评价未启用的旧方案仍只走八维，快照与分数与改造前逐字一致。 */
  public static List<String> componentsOf(Map<String,Object> scheme){return bool(scheme.get("qualitative_enabled"))?EVALUATION_COMPONENTS:BASE_COMPONENTS;}
  /** 旧六维方案只保留历史快照，不再参与新的评分写入与重开重算。 */
  private static void requireEightDimensionScheme(Map<String,Object> scheme){Object version=scheme.get("dimension_version");if(version instanceof Number value&&value.intValue()<2)throw new BusinessException(400,"旧六维方案不可再用于评分，请使用八维模板重新应用并发布后再操作");}
  /** 已存在草稿的刷新/发布同样不允许沿用旧六维方案。 */
  private Map<String,Object> requireEightDimensionSchemeById(Long schemeId){
    Map<String,Object> scheme=schemeById(schemeId);Object version=scheme.get("dimension_version");
    if(version instanceof Number value&&value.intValue()<2)throw new BusinessException(400,"该评价使用的是旧六维方案，请用八维模板重新应用并发布后再评分");
    return scheme;
  }

  public static boolean supports(String component){return EVALUATION_COMPONENTS.contains(component);}

  public BigDecimal componentMaxScore(Long employeeId,YearMonth month,String component) {
    if(!supports(component))throw new BusinessException(400,"不支持的评分项");
    return maxScore(schemeFor(employeeId,month),component);
  }

  private Long writeMonthly(Long employeeId, YearMonth month, Map<String,Object> scheme, String reopenReason) {
    requireEightDimensionScheme(scheme);
    db.queryForMap("select id from employee where id=? for update",employeeId);
    if (isLocked(employeeId, month) && (reopenReason == null || reopenReason.isBlank())) throw new BusinessException(400, "已发布月度汇总必须填写原因后重开");
    MonthlyCalculation calculation = calculate(employeeId, month, scheme);
    var draft = db.queryForList("select id from score_summary where employee_id=? and summary_type='MONTH' and period_key=? and status='DRAFT' order by version desc limit 1", employeeId, month.toString());
    if (!draft.isEmpty()) {
      Long id = number(draft.get(0).get("id")).longValue(); updateMonthly(id, calculation); return id;
    }
    Integer version = nextOrDraftVersion(employeeId, "MONTH", month.toString());
    Map<String,BigDecimal> scores = calculation.scores();
    db.update("insert into score_summary(employee_id,summary_type,period_key,version,scheme_id,exam_score,task_score,mentor_score,station_score,training_score,skill_mentor_score,tech_manager_score,area_manager_score,class_teacher_score,qualitative_score,defense_score,bonus,deduction,component_snapshot,final_score,missing_items,reopen_reason) values(?,'MONTH',?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,cast(? as json),?,?,?)",
      employeeId, month.toString(), version, scheme.get("id"), scores.get("EXAM"), scores.get("TASK"), scores.get("MENTOR"), scores.get("STATION"), scores.get("TRAINING"), scores.get("SKILL_MENTOR"), scores.get("TECH_MANAGER"), scores.get("AREA_MANAGER"), scores.get("CLASS_TEACHER"), scores.get("QUALITATIVE"), scores.get("DEFENSE"), calculation.bonus(), calculation.deduction(), calculation.snapshot(), calculation.finalScore(), String.join(",", calculation.missing()), reopenReason);
    return db.queryForObject("select last_insert_id()", Long.class);
  }

  private void updateMonthly(Long id, MonthlyCalculation c) {
    Map<String,BigDecimal> scores = c.scores();
    db.update("update score_summary set scheme_id=?,exam_score=?,task_score=?,mentor_score=?,station_score=?,training_score=?,skill_mentor_score=?,tech_manager_score=?,area_manager_score=?,class_teacher_score=?,qualitative_score=?,defense_score=?,bonus=?,deduction=?,component_snapshot=cast(? as json),final_score=?,missing_items=?,generated_at=now() where id=? and status='DRAFT'",
      c.schemeId(), scores.get("EXAM"), scores.get("TASK"), scores.get("MENTOR"), scores.get("STATION"), scores.get("TRAINING"), scores.get("SKILL_MENTOR"), scores.get("TECH_MANAGER"), scores.get("AREA_MANAGER"), scores.get("CLASS_TEACHER"), scores.get("QUALITATIVE"), scores.get("DEFENSE"), c.bonus(), c.deduction(), c.snapshot(), c.finalScore(), String.join(",", c.missing()), id);
  }

  private MonthlyCalculation calculate(Long employeeId, YearMonth month, Map<String,Object> scheme) {
    return calculate(employeeId,month,scheme,null);
  }

  /** Read-only projection of the current sources after moving one task/exam to a new month. */
  public Map<String,Object> previewMonthly(Long employeeId,YearMonth month,String type,Long resource,LocalDateTime endsAt){
    return calculate(employeeId,month,schemeFor(employeeId,month),new SourceMove(type,resource,endsAt)).detail();
  }
  record SourceMove(String type,Long resource,LocalDateTime endsAt){}

  private MonthlyCalculation calculate(Long employeeId, YearMonth month, Map<String,Object> scheme,SourceMove move) {
    LocalDate start = month.atDay(1), end = month.atEndOfMonth();
    SourceAggregate exam = examAggregate(employeeId,scheme,move);
    SourceAggregate task = taskAggregate(employeeId,scheme,move);
    boolean taskDefense="TASK_MONTH_V1".equals(scheme.get("monthly_rule_version"));
    var defenseRows=db.queryForList("select d.score,d.full_score,t.name task_name,t.id task_id,t.period_month,d.version,d.id source_id from defense_result d join defense_task t on t.id=d.task_id join defense_task_participant p on p.task_id=t.id and p.employee_id=d.employee_id and p.active_flag=1 where d.employee_id=? and t.period_month=? and d.status='PUBLISHED' and t.status in ('ACTIVE','ENDED')",employeeId,start);
    if(!taskDefense)defenseRows=db.queryForList("select score,full_score,id source_id,version from defense_result where employee_id=? and period_month=? and task_id is null and session_id is null and status='PUBLISHED'",employeeId,start);
    BigDecimal defense=defenseRows.isEmpty()?null:decimal(defenseRows.get(0),"score").multiply(maxScore(scheme,"DEFENSE")).divide(decimal(defenseRows.get(0),"full_score"),8,RoundingMode.HALF_UP);
    Map<String,List<Map<String,Object>>> manual = manualScores(employeeId, start);
    StationAggregate station=stationAggregate(employeeId,month,scheme,manual.getOrDefault("STATION",List.of()));
    // 八维：技能导师取 employee.skill_mentor_user_id，技管老师取 employee.mentor_user_id，区域经理按员工当期在站站点的管辖范围指派。
    ManualAggregate skillMentor=personAggregate(employeeId,month,"SKILL_MENTOR","skill_mentor_user_id","技能导师",manual.getOrDefault("SKILL_MENTOR",List.of()));
    ManualAggregate techManager=personAggregate(employeeId,month,"TECH_MANAGER","mentor_user_id","技管老师",manual.getOrDefault("TECH_MANAGER",List.of()));
    ManualAggregate areaManager=areaManagerAggregate(employeeId,month,manual.getOrDefault("AREA_MANAGER",List.of()),stationIds(employeeId,month));
    // 班主任评价：按员工班级查培训管理员带班班级关系（training_admin_class_scope），多人同一班取平均。
    ManualAggregate classTeacher=classTeacherAggregate(employeeId,month,manual.getOrDefault("CLASS_TEACHER",List.of()));
    Map<String,Map<String,Object>> overrides = overrideScores(employeeId, start);
    Map<String,BigDecimal> sourceScores = new LinkedHashMap<>();
    sourceScores.put("DEFENSE",defense); sourceScores.put("EXAM", exam.score()); sourceScores.put("TASK", task.score());
    sourceScores.put("STATION",station.score());
    sourceScores.put("SKILL_MENTOR",skillMentor.score()); sourceScores.put("TECH_MANAGER",techManager.score()); sourceScores.put("AREA_MANAGER",areaManager.score());
    sourceScores.put("CLASS_TEACHER",classTeacher.score());
    // 定性评价（第九维）：raw 取已提交评分人的平均，再按所属板块均值做 k 平衡，最终得分才能进综合分。
    QualitativeScoreService.PeriodScore qualitative=bool(scheme.get("qualitative_enabled"))?QualitativeScoreService.periodScores(db,"MONTH",start).get(employeeId):null;
    BigDecimal qualitativeScore=qualitative==null?null:QualitativeScoreService.balanceFinal(qualitative.raw(),qualitative.classAverage(),decimal(scheme,"qualitative_adjust_k"));
    sourceScores.put("QUALITATIVE",qualitativeScore);

    Set<String> personalComponents=new HashSet<>();for(var opportunity:db.queryForList("select distinct t.component_type from submission_opportunity o join evaluation_rating_task t on t.id=o.resource_id where o.resource_type='EVALUATION' and o.participant_id=? and o.status='ACTIVE' and o.starts_at<=now() and o.ends_at>now() and t.employee_id=? and t.period_month=?",SecurityUtils.current().id(),employeeId,start))personalComponents.add(opportunity.get("component_type").toString());
    List<Map<String,Object>> components = new ArrayList<>();
    List<String> missing = new ArrayList<>();
    List<EvaluationRules.WeightedScore> weightedScores = new ArrayList<>();
    Map<String,BigDecimal> effectiveScores = new LinkedHashMap<>();
    Map<String,BigDecimal> effectiveInput = new LinkedHashMap<>();
    Map<String,BigDecimal> overrideByCode = new HashMap<>();
    List<String> codes = new ArrayList<>();
    for (String code : componentsOf(scheme)) {
      if("DEFENSE".equals(code)&&!taskDefense&&"QUARTER".equals(scheme.get("defense_scope")))continue;
      Map<String,Object> override = overrides.get(code);
      BigDecimal overrideScore = override == null || ("DEFENSE".equals(code)&&taskDefense) ? null : decimal(override, "override_score");
      overrideByCode.put(code, overrideScore);
      effectiveInput.put(code, overrideScore != null ? overrideScore : sourceScores.get(code));
      codes.add(code);
    }
    for (ComponentScore component : componentScores(codes,scheme,effectiveInput,missing)) {
      String code = component.code();
      BigDecimal source = sourceScores.get(code);
      BigDecimal overrideScore = overrideByCode.get(code);
      BigDecimal effective = component.score();
      Map<String,Object> override = overrides.get(code);
      weightedScores.add(new EvaluationRules.WeightedScore(component.enabled(),component.weight(),component.normalized()));
      effectiveScores.put(code, effective);
      Map<String,Object> item = new LinkedHashMap<>();
      item.put("personalOpportunity",personalComponents.contains(code)); item.put("code", code); item.put("enabled", component.enabled()); item.put("weight", component.weight()); item.put("fullScore", component.fullScore()); item.put("sourceType", AUTO_COMPONENTS.contains(code) ? "AUTO" : "MANUAL");
      item.put("sourceScore", source); item.put("overrideScore", overrideScore); item.put("effectiveScore", effective); item.put("weightedScore", component.contribution() == null ? null : component.contribution().setScale(2, RoundingMode.HALF_UP));
      item.put("status", !component.enabled() ? "DISABLED" : effective == null ? "PENDING" : overrideScore != null ? "OVERRIDDEN" : AUTO_COMPONENTS.contains(code) ? "AUTOMATIC" : "SUBMITTED");
      if("EXAM".equals(code)){
        item.put("breakdown",exam.items());
        // 维度启用但方案一场考试都没选：不静默按 0 分处理，明确给出缺项原因。
        if(!exam.configured())item.put("missingReason","方案未选择考试场次，考试成绩不计入综合分");
      }
      if("TASK".equals(code)){
        item.put("breakdown",task.items());
        // 维度启用但方案一个任务都没选：不静默按 0 分处理，明确给出缺项原因。
        if(!task.configured())item.put("missingReason","方案未选择任务成果，任务成绩不计入综合分");
      }
      if("DEFENSE".equals(code)){
        item.put("breakdown",defenseRows.stream().map(row->{var value=new LinkedHashMap<String,Object>();value.put("taskName",row.get("task_name"));value.put("taskId",row.get("task_id"));value.put("month",month.toString());value.put("status","PUBLISHED");value.put("version",row.get("version"));value.put("sourceId",row.get("source_id"));value.put("score",row.get("score"));value.put("fullScore",row.get("full_score"));return value;}).toList());
        if(defenseRows.isEmpty()){
          var assignment=db.queryForList("select t.id,t.name,t.status,(select count(*) from defense_result d where d.task_id=t.id and d.employee_id=p.employee_id) entered from defense_task t left join defense_task_participant p on p.task_id=t.id and p.employee_id=? and p.active_flag=1 where t.period_month=? and t.talent_batch_id=(select batch_id from employee where id=?) and t.status<>'CANCELLED' order by (p.employee_id is not null) desc,t.id desc",employeeId,start,employeeId);
          String reason=assignment.isEmpty()?"当月未创建答辩任务":db.queryForObject("select count(*) from defense_task_participant where employee_id=? and period_month=? and active_flag=1",Integer.class,employeeId,start)==0?"员工尚未分配答辩任务":number(assignment.get(0).get("entered")).intValue()==0?"答辩成绩未录入":"答辩成绩尚未发布";
          item.put("missingReason",reason);
        }
        item.put("recordedButDisabled",!component.enabled()&&!defenseRows.isEmpty());
      }
      ManualAggregate manualAggregate=switch(code){case "SKILL_MENTOR"->skillMentor;case "TECH_MANAGER"->techManager;case "AREA_MANAGER"->areaManager;case "CLASS_TEACHER"->classTeacher;default->null;};
      if("STATION".equals(code)){item.put("breakdown",station.entries());item.put("aggregationMode",station.mode());item.put("submittedCount",station.submitted());item.put("requiredCount",station.required());}
      if(manualAggregate!=null){
        item.put("breakdown",manualAggregate.entries());item.put("submittedCount",manualAggregate.submitted());item.put("requiredCount",manualAggregate.required());item.put("partialScore",manualAggregate.partialScore());
        String names=manualAggregate.entries().stream().map(x->Objects.toString(x.get("evaluatorName"),"")).filter(x->!x.isBlank()).distinct().collect(java.util.stream.Collectors.joining("、"));
        if(!names.isBlank())item.put("evaluatorName",names);
      }
      if("QUALITATIVE".equals(code))putQualitativeDetail(item,qualitative,qualitativeScore,scheme);
      if (override != null) { item.put("overrideReason", override.get("reason")); item.put("overrideBy", override.get("operator_name")); item.put("overrideAt", override.get("updated_at")); }
      components.add(item);
    }
    BigDecimal bonus = sumAdjustment(employeeId, start, "BONUS").min(decimal(scheme, "bonus_cap"));
    BigDecimal deduction = sumAdjustment(employeeId, start, "DEDUCTION").min(decimal(scheme, "deduction_cap"));
    BigDecimal finalScore = EvaluationRules.finalScore(weightedScores,bonus,deduction);
    boolean pendingRevision=db.queryForObject("select count(*) from evaluation_revision_member m join evaluation_revision_group g on g.id=m.group_id where m.employee_id=? and m.period_key=? and m.summary_type='MONTH' and g.status='DRAFT'",Integer.class,employeeId,month.toString())>0;
    boolean locked = isLocked(employeeId, month) && !pendingRevision;
    if(pendingRevision){
      Set<String> allowed=new HashSet<>();for(var permit:db.queryForList("select p.component_type,p.scope_id from evaluation_revision_permission p join evaluation_revision_group g on g.id=p.group_id where p.employee_id=? and p.period_month=? and p.reviewer_id=? and g.status='DRAFT'",employeeId,start,SecurityUtils.current().id()))allowed.add(permit.get("component_type")+":"+permit.get("scope_id"));
      for(var component:components){String code=component.get("code").toString();if(!List.of("STATION","SKILL_MENTOR","TECH_MANAGER","AREA_MANAGER","CLASS_TEACHER").contains(code))continue;
        if(!allowed.contains(code+":0"))component.put("canEvaluate",false);
        Object breakdown=component.get("breakdown");if(breakdown instanceof List<?> entries)for(Object raw:entries)if(raw instanceof Map<?,?>){@SuppressWarnings("unchecked") var entry=(Map<String,Object>)raw;long scope="STATION".equals(code)?((Number)entry.get("stationId")).longValue():0;if(!allowed.contains(code+":"+scope))entry.put("canEvaluate",false);}
      }
    }
    Map<String,Object> detail = new LinkedHashMap<>();
    detail.put("employeeId", employeeId); detail.put("month", month.toString()); detail.put("period","MONTH"); detail.put("periodKey", month.toString()); detail.put("schemeId", scheme.get("id")); detail.put("schemeVersion", scheme.get("version")); detail.put("templateId",scheme.get("template_id"));detail.put("templateName",scheme.get("template_name"));detail.put("locked", locked);
    detail.put("pendingRevision",pendingRevision); detail.put("components", components); detail.put("bonus", bonus); detail.put("deduction", deduction); detail.put("finalScore", finalScore); detail.put("missingItems", missing);
    String snapshot = toJson(Map.of("schemeId", scheme.get("id"), "schemeVersion", scheme.get("version"), "components", components));
    return new MonthlyCalculation(number(scheme.get("id")).longValue(), detail, effectiveScores, bonus, deduction, finalScore, missing, snapshot);
  }

  private Map<String,List<Map<String,Object>>> manualScores(Long employeeId, LocalDate month) {
    Map<String,List<Map<String,Object>>> result = new HashMap<>();
    for (var row : db.queryForList("select m.*,u.display_name evaluator_name from monthly_evaluation m join sys_user u on u.id=m.evaluator_user_id where m.employee_id=? and m.period_month=? order by m.submitted_at", employeeId, month))
      result.computeIfAbsent(String.valueOf(row.get("evaluator_type")),ignored->new ArrayList<>()).add(row);
    return result;
  }

  /**
   * 任务成果维度取数：与考试同口径，只看方案快照 `score_scheme_source_weight` 里勾选的任务成果，
   * **与任务落在哪个月无关**。勾选的任务视为必须完成：没有已通过提交且截止时间已过的按 0 分计入并标注；
   * 未勾选的任务即使有成绩也不参与，也不产生缺项，更不会参与权重兜底。
   */
  private SourceAggregate taskAggregate(Long employeeId,Map<String,Object> scheme,SourceMove move){
    Long moved=move!=null&&"TASK".equals(move.type())?move.resource():null;
    LocalDateTime movedEnds=move==null?null:move.endsAt();
    var rows=db.queryForList("""
      select 'TASK' source_kind,t.id source_id,t.title source_name,
        coalesce((select s.score from task_submission s where s.assignment_id=a.id and s.status='APPROVED' order by s.submission_version desc limit 1),
          case when (case when t.id=? then ? else t.deadline end)<now() then 0 end) score_percent,
        case when exists(select 1 from task_submission s where s.assignment_id=a.id and s.status='APPROVED') then 0
          when (case when t.id=? then ? else t.deadline end)<now() then 1 else 0 end absent,
        a.status source_status
      from challenge_task t
      join score_scheme_source_weight w on w.scheme_id=? and w.component_type='TASK' and w.source_kind='TASK' and w.source_id=t.id
      left join task_assignment a on a.task_id=t.id and a.employee_id=?
      order by t.deadline,t.id
      """,moved,movedEnds,moved,movedEnds,scheme.get("id"),employeeId);
    return automaticAggregate(rows,scheme,"TASK");
  }

  private SourceAggregate automaticAggregate(List<Map<String,Object>> rows,Map<String,Object> scheme,String component){
    Map<String,BigDecimal> configured=configuredSources(scheme,component);
    var sources=rows.stream().map(row->new EvaluationRules.SourceScore(sourceCode(row),decimal(row,"score_percent"))).toList();
    var weighted=EvaluationRules.weightedConfiguredSources(sources,configured);
    Map<String,EvaluationRules.WeightedSource> byCode=new LinkedHashMap<>();
    weighted.forEach(item->byCode.put(item.sourceCode(),item));
    var items=new ArrayList<Map<String,Object>>();
    for(var row:rows){
      String code=sourceCode(row);var value=byCode.get(code);
      // 未勾选的来源不参与计分，也不进明细（查询已按方案勾选过滤，这里是防御性跳过）。
      if(value==null)continue;
      var item=new LinkedHashMap<String,Object>();
      boolean absent=row.get("absent") instanceof Number flag&&flag.intValue()==1;
      item.put("sourceCode",code);item.put("sourceKind",row.get("source_kind"));item.put("sourceId",number(row.get("source_id")));
      item.put("name",row.get("source_name"));item.put("scorePercent",value.scorePercent());item.put("weight",value.weight().setScale(2,RoundingMode.HALF_UP));
      item.put("contribution",value.contribution()==null?null:value.contribution().setScale(2,RoundingMode.HALF_UP));
      item.put("status",absent?"ABSENT":value.weight().compareTo(BigDecimal.ZERO)==0?"IGNORED":value.scorePercent()==null?"PENDING":"READY");
      if(absent)item.put("note","EXAM".equals(component)?"缺考，按 0 分计入":"未提交，按 0 分计入");
      items.add(item);
    }
    BigDecimal percent=EvaluationRules.weightedSourceScore(weighted);
    return new SourceAggregate(scalePercent(percent,maxScore(scheme,component)),items,!configured.isEmpty());
  }

  /** 明细来源编码：考试区分 PLAN/LEGACY，任务固定 TASK，保证不同来源的 id 撞号时不会互相覆盖权重。 */
  private static String sourceCode(Map<String,Object> row){Object kind=row.get("source_kind");Object id=row.get("source_id");return id instanceof Number number?ExamSourceRef.code(kind==null?null:String.valueOf(kind),number):null;}

  /** 班主任评价：员工所在班级绑定的培训管理员（training_admin_class_scope），全部提交后取平均。 */
  private ManualAggregate classTeacherAggregate(Long employeeId,YearMonth month,List<Map<String,Object>> rows){
    ReviewerPlan plan=reviewerPlan(employeeId,month,"CLASS_TEACHER",0);
    if(plan.explicit())return assignedAggregate(plan,rows,"TRAINING_ADMIN");
    return manualAverage(classTeacherReviewers(employeeId),rows,"TRAINING_ADMIN");
  }

  /** 班主任评分人：培训管理员带班班级关系中与员工档案班级相同的启用账号。 */
  public Map<Long,String> classTeacherReviewers(Long employeeId){
    Map<Long,String> result=new LinkedHashMap<>();
    Long classId=db.queryForObject("select class_id from employee where id=?",Long.class,employeeId);
    if(classId==null)return result;
    for(var row:db.queryForList("select distinct u.id,u.display_name from training_admin_class_scope s join sys_user u on u.id=s.user_id where s.class_id=? and u.enabled=true and exists(select 1 from sys_user_role r where r.user_id=u.id and r.role_code='TRAINING_ADMIN') order by u.display_name,u.id",classId))
      result.put(number(row.get("id")).longValue(),Objects.toString(row.get("display_name"),"班主任"));
    return result;
  }

  private StationAggregate stationAggregate(Long employeeId,YearMonth month,Map<String,Object> scheme,List<Map<String,Object>> rows){
    List<StationPeriod> periods=stationPeriods(employeeId,month);Map<Long,BigDecimal> weights=new LinkedHashMap<>();
    var manualWeights=db.queryForList("select station_id,weight from monthly_station_weight where employee_id=? and period_month=?",employeeId,month.atDay(1));
    String mode=manualWeights.isEmpty()?Objects.toString(scheme.get("station_aggregation_mode"),"AUTO_BY_DAYS"):"MANUAL";
    if(!manualWeights.isEmpty())for(var row:manualWeights)weights.put(number(row.get("station_id")).longValue(),decimal(row,"weight"));
    else if("PRIMARY_STATION".equals(mode)&&!periods.isEmpty()){
      StationPeriod primary=periods.stream().max(Comparator.comparingLong(StationPeriod::days)).orElseThrow();for(var period:periods)weights.put(period.stationId(),period.stationId().equals(primary.stationId())?new BigDecimal("100"):BigDecimal.ZERO);
    }else{
      long totalDays=periods.stream().mapToLong(StationPeriod::days).sum();for(var period:periods)weights.put(period.stationId(),totalDays==0?BigDecimal.ZERO:new BigDecimal(period.days()).multiply(new BigDecimal("100")).divide(new BigDecimal(totalDays),8,RoundingMode.HALF_UP));
    }
    Map<Long,List<Map<String,Object>>> byStation=new LinkedHashMap<>();for(var row:rows)byStation.computeIfAbsent(number(row.get("scope_id")).longValue(),ignored->new ArrayList<>()).add(row);
    var entries=new ArrayList<Map<String,Object>>();BigDecimal total=BigDecimal.ZERO;int required=0,submitted=0;boolean complete=true;
    for(var period:periods){BigDecimal weight=weights.getOrDefault(period.stationId(),BigDecimal.ZERO);List<Map<String,Object>> ratings=byStation.getOrDefault(period.stationId(),List.of());ReviewerPlan plan=reviewerPlan(employeeId,month,"STATION",period.stationId());BigDecimal stationScore;List<Map<String,Object>> evaluationEntries;boolean canEvaluate;
      if(plan.explicit()){ManualAggregate assigned=assignedAggregate(plan,ratings,"STATION_MANAGER");stationScore=assigned.score();evaluationEntries=assigned.entries();canEvaluate=evaluationEntries.stream().anyMatch(x->Boolean.TRUE.equals(x.get("canEvaluate")));}
      else{stationScore=EvaluationRules.average(ratings.stream().map(x->decimal(x,"score")).toList());evaluationEntries=ratings.stream().map(this::manualEntry).toList();Integer managed=db.queryForObject("select count(*) from station_manager_scope where station_id=? and user_id=?",Integer.class,period.stationId(),SecurityUtils.current().id());canEvaluate="STATION_MANAGER".equals(SecurityUtils.current().role())&&managed!=null&&managed>0;}
      if(weight.compareTo(BigDecimal.ZERO)>0){required++;if(stationScore==null)complete=false;else{submitted++;total=total.add(stationScore.multiply(weight).divide(new BigDecimal("100"),8,RoundingMode.HALF_UP));}}
      var item=new LinkedHashMap<String,Object>();item.put("stationId",period.stationId());item.put("stationName",period.name());item.put("days",period.days());item.put("weight",weight.setScale(2,RoundingMode.HALF_UP));item.put("score",stationScore);item.put("status",weight.compareTo(BigDecimal.ZERO)==0?"IGNORED":stationScore==null?"PENDING":"SUBMITTED");item.put("evaluations",evaluationEntries);item.put("reviewerCount",evaluationEntries.size());item.put("submittedCount",evaluationEntries.stream().filter(x->x.get("score")!=null).count());item.put("canEvaluate",canEvaluate);entries.add(item);
    }
    return new StationAggregate(complete&&required>0?total.setScale(2,RoundingMode.HALF_UP):null,entries,mode,required,submitted);
  }

  List<StationPeriod> stationPeriods(Long employeeId,YearMonth month){
    Map<String,Object> employee=db.queryForMap("select station_id,onboard_date from employee where id=?",employeeId);LocalDate start=month.atDay(1),endExclusive=month.plusMonths(1).atDay(1);Object onboard=employee.get("onboard_date");if(onboard!=null&&toDate(onboard).isAfter(start))start=toDate(onboard);if(!start.isBefore(endExclusive))return List.of();
    var changes=db.queryForList("select current_station_id,requested_station_id,reviewed_at from station_change_request where employee_id=? and status='APPROVED' and reviewed_at is not null order by reviewed_at,id",employeeId);
    Long stationAtStart=null;for(var change:changes){LocalDate day=toDate(change.get("reviewed_at"));if(!day.isBefore(start)){stationAtStart=change.get("current_station_id")==null?null:number(change.get("current_station_id")).longValue();break;}stationAtStart=change.get("requested_station_id")==null?null:number(change.get("requested_station_id")).longValue();}
    if(stationAtStart==null&&employee.get("station_id")!=null)stationAtStart=number(employee.get("station_id")).longValue();
    Map<Long,Long> days=new LinkedHashMap<>();LocalDate cursor=start;Long current=stationAtStart;
    for(var change:changes){LocalDate day=toDate(change.get("reviewed_at"));if(day.isBefore(start)||!day.isBefore(endExclusive))continue;if(day.isAfter(cursor)&&current!=null)days.merge(current,ChronoUnit.DAYS.between(cursor,day),Long::sum);cursor=day;current=change.get("requested_station_id")==null?null:number(change.get("requested_station_id")).longValue();}
    if(cursor.isBefore(endExclusive)&&current!=null)days.merge(current,ChronoUnit.DAYS.between(cursor,endExclusive),Long::sum);
    var result=new ArrayList<StationPeriod>();for(var entry:days.entrySet()){String name=db.queryForObject("select name from service_station where id=?",String.class,entry.getKey());result.add(new StationPeriod(entry.getKey(),name,entry.getValue()));}return result;
  }

  @Transactional
  public void replaceStationWeights(Long employeeId,YearMonth month,Map<Long,BigDecimal> weights,Long operatorId){
    Set<Long> available=new LinkedHashSet<>();stationPeriods(employeeId,month).forEach(x->available.add(x.stationId()));
    if(weights.isEmpty()||!available.equals(weights.keySet()))throw new BusinessException(400,"手动站点权重必须覆盖该员工当月全部在站记录");
    if(weights.values().stream().anyMatch(value->value==null||value.compareTo(BigDecimal.ZERO)<0))throw new BusinessException(400,"手动站点权重不能小于0");BigDecimal total=weights.values().stream().reduce(BigDecimal.ZERO,BigDecimal::add);if(total.compareTo(new BigDecimal("100"))!=0)throw new BusinessException(400,"手动站点权重之和必须为100%");
    db.update("delete from monthly_station_weight where employee_id=? and period_month=?",employeeId,month.atDay(1));for(var entry:weights.entrySet())db.update("insert into monthly_station_weight(employee_id,period_month,station_id,weight,updated_by) values(?,?,?,?,?)",employeeId,month.atDay(1),entry.getKey(),entry.getValue(),operatorId);refreshDraftIfPresent(employeeId,month);
  }

  @Transactional public void clearStationWeights(Long employeeId,YearMonth month){db.update("delete from monthly_station_weight where employee_id=? and period_month=?",employeeId,month.atDay(1));refreshDraftIfPresent(employeeId,month);}

  public boolean stationApplies(Long employeeId,YearMonth month,Long stationId){return stationPeriods(employeeId,month).stream().anyMatch(x->x.stationId().equals(stationId));}

  private Map<String,Object> manualEntry(Map<String,Object> row){var item=new LinkedHashMap<String,Object>();item.put("evaluatorId",row.get("evaluator_user_id"));item.put("evaluatorName",row.get("evaluator_name"));item.put("score",row.get("score"));item.put("comment",row.get("comment"));item.put("submittedAt",row.get("submitted_at"));return item;}
  private ReviewerPlan reviewerPlan(Long employeeId,YearMonth month,String component,long scopeId){
    var tasks=db.queryForList("select id from evaluation_rating_task where employee_id=? and period_month=? and component_type=? and scope_id=? and status='ACTIVE'",employeeId,month.atDay(1),component,scopeId);
    if(tasks.isEmpty())return new ReviewerPlan(false,new LinkedHashMap<>());Long taskId=number(tasks.get(0).get("id")).longValue();Map<Long,String> reviewers=new LinkedHashMap<>();
    for(var row:db.queryForList("select u.id,u.display_name from evaluation_rating_reviewer r join sys_user u on u.id=r.reviewer_user_id where r.task_id=? and r.status='ACTIVE' order by u.display_name,u.id",taskId))reviewers.put(number(row.get("id")).longValue(),Objects.toString(row.get("display_name"),"评分人"));
    return new ReviewerPlan(true,reviewers);
  }
  private ManualAggregate assignedAggregate(ReviewerPlan plan,List<Map<String,Object>> rows,String role){
    Map<Long,Map<String,Object>> submittedRows=new LinkedHashMap<>();for(var row:rows)submittedRows.put(number(row.get("evaluator_user_id")).longValue(),row);
    var entries=new ArrayList<Map<String,Object>>();var scores=new ArrayList<BigDecimal>();for(var reviewer:plan.reviewers().entrySet()){Map<String,Object> row=submittedRows.get(reviewer.getKey());var item=new LinkedHashMap<String,Object>();item.put("evaluatorId",reviewer.getKey());item.put("evaluatorName",reviewer.getValue());item.put("score",row==null?null:decimal(row,"score"));item.put("comment",row==null?null:row.get("comment"));item.put("submittedAt",row==null?null:row.get("submitted_at"));item.put("status",row==null?"PENDING":"SUBMITTED");item.put("canEvaluate",role.equals(SecurityUtils.current().role())&&SecurityUtils.current().id().equals(reviewer.getKey()));entries.add(item);if(row!=null)scores.add(decimal(row,"score"));}
    BigDecimal partial=EvaluationRules.average(scores),score=EvaluationRules.completedAverage(scores,plan.reviewers().size());return new ManualAggregate(score,partial,entries,plan.reviewers().size(),scores.size());
  }

  /** 单人评分维度（技能导师评价、技管老师评价）：按员工档案字段确定评分人，仍支持评分任务显式指派覆盖。 */
  private ManualAggregate personAggregate(Long employeeId,YearMonth month,String component,String field,String label,List<Map<String,Object>> rows){
    ReviewerPlan plan=reviewerPlan(employeeId,month,component,0);
    if(plan.explicit())return assignedAggregate(plan,rows,"MENTOR");
    return manualAverage(personReviewers(employeeId,field,label),rows,"MENTOR");
  }

  private ManualAggregate quarterPersonAggregate(Long employeeId,String key,String component,String field,String label,List<Map<String,Object>> rows){
    ReviewerPlan plan=quarterReviewerPlan(employeeId,key,component,0);
    if(plan.explicit())return assignedAggregate(plan,rows,"MENTOR");
    return manualAverage(personReviewers(employeeId,field,label),rows,"MENTOR");
  }

  private Map<Long,String> personReviewers(Long employeeId,String field,String label){
    Map<String,Object> employee=db.queryForMap("select e."+field+" reviewer_id,u.display_name reviewer_name from employee e left join sys_user u on u.id=e."+field+" where e.id=?",employeeId);
    Map<Long,String> expected=new LinkedHashMap<>();
    if(employee.get("reviewer_id")!=null)expected.put(number(employee.get("reviewer_id")).longValue(),Objects.toString(employee.get("reviewer_name"),label));
    return expected;
  }

  /** 区域经理评价：按员工当期在站站点查 area_manager_scope，多个区域经理全部提交后取平均。 */
  private ManualAggregate areaManagerAggregate(Long employeeId,YearMonth month,List<Map<String,Object>> rows,Set<Long> stations){
    ReviewerPlan plan=reviewerPlan(employeeId,month,"AREA_MANAGER",0);
    if(plan.explicit())return assignedAggregate(plan,rows,"AREA_MANAGER");
    return manualAverage(areaManagers(stations),rows,"AREA_MANAGER");
  }

  private ManualAggregate quarterAreaManagerAggregate(Long employeeId,String key,List<Map<String,Object>> rows,Set<Long> stations){
    ReviewerPlan plan=quarterReviewerPlan(employeeId,key,"AREA_MANAGER",0);
    if(plan.explicit())return assignedAggregate(plan,rows,"AREA_MANAGER");
    return manualAverage(areaManagers(stations),rows,"AREA_MANAGER");
  }

  private Map<Long,String> areaManagers(Collection<Long> stations){
    Map<Long,String> result=new LinkedHashMap<>();
    if(stations==null||stations.isEmpty())return result;
    String placeholders=String.join(",",Collections.nCopies(stations.size(),"?"));
    for(var row:db.queryForList("select distinct u.id,u.display_name from area_manager_scope s join sys_user u on u.id=s.user_id where s.station_id in ("+placeholders+") and u.enabled=true and exists(select 1 from sys_user_role r where r.user_id=u.id and r.role_code='AREA_MANAGER') order by u.display_name,u.id",stations.toArray()))
      result.put(number(row.get("id")).longValue(),Objects.toString(row.get("display_name"),"区域经理"));
    return result;
  }

  private ManualAggregate manualAverage(Map<Long,String> expected,List<Map<String,Object>> rows,String role){
    Map<Long,Map<String,Object>> submitted=new LinkedHashMap<>();
    for(var row:rows)submitted.put(number(row.get("evaluator_user_id")).longValue(),row);
    var entries=new ArrayList<Map<String,Object>>();var scores=new ArrayList<BigDecimal>();
    for(var reviewer:expected.entrySet()){
      Map<String,Object> row=submitted.get(reviewer.getKey());var item=new LinkedHashMap<String,Object>();
      item.put("evaluatorId",reviewer.getKey());item.put("evaluatorName",reviewer.getValue());item.put("score",row==null?null:decimal(row,"score"));item.put("comment",row==null?null:row.get("comment"));item.put("submittedAt",row==null?null:row.get("submitted_at"));item.put("status",row==null?"PENDING":"SUBMITTED");
      item.put("canEvaluate",role.equals(SecurityUtils.current().role())&&SecurityUtils.current().id().equals(reviewer.getKey()));entries.add(item);if(row!=null)scores.add(decimal(row,"score"));
    }
    return new ManualAggregate(EvaluationRules.completedAverage(scores,expected.size()),EvaluationRules.average(scores),entries,expected.size(),scores.size());
  }

  private Set<Long> stationIds(Long employeeId,YearMonth month){Set<Long> ids=new LinkedHashSet<>();for(var period:stationPeriods(employeeId,month))ids.add(period.stationId());return ids;}

  private Set<Long> quarterStationIds(Long employeeId,String key){
    Set<Long> ids=new LinkedHashSet<>();YearMonth start=quarterStart(key),end=quarterEnd(key);
    for(YearMonth month=start;!month.isAfter(end);month=month.plusMonths(1))ids.addAll(stationIds(employeeId,month));
    return ids;
  }

  private LocalDate toDate(Object value){if(value instanceof LocalDate d)return d;if(value instanceof LocalDateTime d)return d.toLocalDate();if(value instanceof java.sql.Timestamp t)return t.toLocalDateTime().toLocalDate();if(value instanceof java.sql.Date d)return d.toLocalDate();return LocalDate.parse(String.valueOf(value).substring(0,10));}

  private Map<String,Map<String,Object>> overrideScores(Long employeeId, LocalDate month) {
    Map<String,Map<String,Object>> result = new HashMap<>();
    for (var row : db.queryForList("select o.*,u.display_name operator_name from score_component_override o join sys_user u on u.id=o.created_by where o.employee_id=? and o.period_month=?", employeeId, month)) result.put(String.valueOf(row.get("component_type")), row);
    return result;
  }

  private Integer nextOrDraftVersion(Long employeeId, String type, String key) {
    return db.queryForObject("select coalesce(max(version),0)+1 from score_summary where employee_id=? and summary_type=? and period_key=?", Integer.class, employeeId, type, key);
  }

  private BigDecimal sumAdjustment(Long employeeId, LocalDate month, String type) { BigDecimal value = db.queryForObject("select coalesce(sum(points),0) from score_adjustment where employee_id=? and period_month=? and period_type='MONTH' and adjustment_type=?", BigDecimal.class, employeeId, month, type); return value == null ? BigDecimal.ZERO : value; }
  public BigDecimal sumQuarterAdjustment(Long employeeId,String key,String type){BigDecimal value=db.queryForObject("select coalesce(sum(points),0) from score_adjustment where employee_id=? and period_type='QUARTER' and period_key=? and adjustment_type=?",BigDecimal.class,employeeId,key,type);return value==null?BigDecimal.ZERO:value;}
  public List<Map<String,Object>> quarterAdjustments(Long employeeId,String key){return db.queryForList("select a.id,a.adjustment_type,a.points,a.reason,a.created_at,a.source,u.display_name creator_name from score_adjustment a left join sys_user u on u.id=a.created_by where a.employee_id=? and a.period_type='QUARTER' and a.period_key=? order by a.id",employeeId,key);}
  private BigDecimal cap(Map<String,Object> scheme,String key){BigDecimal value=decimal(scheme,key);return value==null?new BigDecimal("10"):value;}
  public boolean quarterStationApplies(Long employeeId,String key,Long stationId){
    YearMonth start=quarterStart(key),end=quarterEnd(key);
    for(YearMonth month=start;!month.isAfter(end);month=month.plusMonths(1))if(stationApplies(employeeId,month,stationId))return true;
    return false;
  }
  private Map<String,List<Map<String,Object>>> quarterScores(Long employeeId,String key){
    Map<String,List<Map<String,Object>>> result=new HashMap<>();
    for(var row:db.queryForList("select q.*,u.display_name evaluator_name from quarter_evaluation q join sys_user u on u.id=q.evaluator_user_id where q.employee_id=? and q.period_key=? order by q.submitted_at",employeeId,key))
      result.computeIfAbsent(String.valueOf(row.get("evaluator_type")),ignored->new ArrayList<>()).add(row);
    return result;
  }
  private ManualAggregate quarterClassTeacherAggregate(Long employeeId,String key,List<Map<String,Object>> rows){
    ReviewerPlan plan=quarterReviewerPlan(employeeId,key,"CLASS_TEACHER",0);
    if(plan.explicit())return assignedAggregate(plan,rows,"TRAINING_ADMIN");
    return manualAverage(classTeacherReviewers(employeeId),rows,"TRAINING_ADMIN");
  }
  private StationAggregate quarterStationAggregate(Long employeeId,String key,YearMonth start,YearMonth end,List<Map<String,Object>> rows){
    Map<Long,Long> days=new LinkedHashMap<>();Map<Long,String> names=new LinkedHashMap<>();
    for(YearMonth month=start;!month.isAfter(end);month=month.plusMonths(1))for(var period:stationPeriods(employeeId,month)){days.merge(period.stationId(),period.days(),Long::sum);names.putIfAbsent(period.stationId(),period.name());}
    long totalDays=days.values().stream().mapToLong(Long::longValue).sum();
    Map<Long,List<Map<String,Object>>> byStation=new LinkedHashMap<>();
    for(var row:rows)byStation.computeIfAbsent(number(row.get("scope_id")).longValue(),ignored->new ArrayList<>()).add(row);
    var entries=new ArrayList<Map<String,Object>>();BigDecimal total=BigDecimal.ZERO;int required=0,submitted=0;boolean complete=true;
    for(var entry:days.entrySet()){
      BigDecimal weight=totalDays==0?BigDecimal.ZERO:new BigDecimal(entry.getValue()).multiply(new BigDecimal("100")).divide(new BigDecimal(totalDays),8,RoundingMode.HALF_UP);
      List<Map<String,Object>> ratings=byStation.getOrDefault(entry.getKey(),List.of());
      ReviewerPlan plan=quarterReviewerPlan(employeeId,key,"STATION",entry.getKey());
      BigDecimal score;List<Map<String,Object>> evaluationEntries;boolean canEvaluate;int reviewerCount,submittedCount;
      if(plan.explicit()){
        ManualAggregate assigned=assignedAggregate(plan,ratings,"STATION_MANAGER");
        score=assigned.score();evaluationEntries=assigned.entries();canEvaluate=evaluationEntries.stream().anyMatch(x->Boolean.TRUE.equals(x.get("canEvaluate")));
        reviewerCount=assigned.required();submittedCount=assigned.submitted();
      }else{
        score=EvaluationRules.average(ratings.stream().map(x->decimal(x,"score")).toList());
        evaluationEntries=ratings.stream().map(this::manualEntry).toList();
        canEvaluate="STATION_MANAGER".equals(SecurityUtils.current().role())&&db.queryForObject("select count(*) from station_manager_scope where station_id=? and user_id=?",Integer.class,entry.getKey(),SecurityUtils.current().id())>0;
        reviewerCount=evaluationEntries.size();submittedCount=evaluationEntries.size();
      }
      if(weight.compareTo(BigDecimal.ZERO)>0){required++;if(score==null)complete=false;else{submitted++;total=total.add(score.multiply(weight).divide(new BigDecimal("100"),8,RoundingMode.HALF_UP));}}
      var item=new LinkedHashMap<String,Object>();item.put("stationId",entry.getKey());item.put("stationName",names.get(entry.getKey()));item.put("days",entry.getValue());item.put("weight",weight.setScale(2,RoundingMode.HALF_UP));item.put("score",score);item.put("status",weight.compareTo(BigDecimal.ZERO)==0?"IGNORED":score==null?"PENDING":"SUBMITTED");item.put("evaluations",evaluationEntries);item.put("reviewerCount",reviewerCount);item.put("submittedCount",submittedCount);item.put("canEvaluate",canEvaluate);entries.add(item);
    }
    return new StationAggregate(complete&&required>0?total.setScale(2,RoundingMode.HALF_UP):null,entries,"AUTO_BY_DAYS",required,submitted);
  }
  /** 季度评分任务存在时按显式指派评分人聚合；没有任务时沿用导师关系与站点负责人推导。 */
  private ReviewerPlan quarterReviewerPlan(Long employeeId,String key,String component,long scopeId){
    var tasks=db.queryForList("select id from evaluation_quarter_rating_task where employee_id=? and period_key=? and component_type=? and scope_id=? and status='ACTIVE'",employeeId,key,component,scopeId);
    if(tasks.isEmpty())return new ReviewerPlan(false,new LinkedHashMap<>());
    Long taskId=number(tasks.get(0).get("id")).longValue();Map<Long,String> reviewers=new LinkedHashMap<>();
    for(var row:db.queryForList("select u.id,u.display_name from evaluation_quarter_rating_reviewer r join sys_user u on u.id=r.reviewer_user_id where r.task_id=? and r.status='ACTIVE' order by u.display_name,u.id",taskId))reviewers.put(number(row.get("id")).longValue(),Objects.toString(row.get("display_name"),"评分人"));
    return new ReviewerPlan(true,reviewers);
  }
  private Map<String,Object> quarterDefense(Long employee,String key){
    var rows=db.queryForList("select d.id,d.score,d.full_score,d.version,d.session_id,s.stage_no from defense_result d join defense_session s on s.id=d.session_id join employee e on e.id=d.employee_id where d.employee_id=? and s.talent_batch_id=e.batch_id and s.period_key=? and d.status='PUBLISHED' order by d.version desc,d.id desc limit 1",employee,key);
    return rows.isEmpty()?null:rows.get(0);
  }
  private Map<String,Object> quarterDefenseItem(Map<String,Object> row){var value=new LinkedHashMap<String,Object>();value.put("sourceId",row.get("id"));value.put("sessionId",row.get("session_id"));value.put("stageNo",row.get("stage_no"));value.put("version",row.get("version"));value.put("score",row.get("score"));value.put("fullScore",row.get("full_score"));value.put("status","PUBLISHED");return value;}
  /**
   * 考试维度取数：只看方案快照 `score_scheme_source_weight` 里勾选了哪几场考试，**与考试落在哪个月无关**。
   * 勾选的场次视为必须参加：员工没有有效成绩（无安排 / 无答卷 / 未交卷）且考试已结束的，按缺考记 0 分并在明细标注；
   * 未勾选的考试即使有成绩也不参与，也不会产生缺考。
   */
  SourceAggregate examAggregate(Long employeeId,Map<String,Object> scheme,SourceMove move){
    Long moved=move!=null&&"EXAM".equals(move.type())?move.resource():null;
    LocalDateTime movedEnds=move==null?null:move.endsAt();
    var rows=new ArrayList<Map<String,Object>>(db.queryForList("""
      select source_kind,source_id,source_name,score_percent,case when attempt_count=0 and ended=1 then 1 else 0 end absent from (
        select 'PLAN' source_kind,p.id source_id,p.name source_name,
          coalesce((select max(a.total_score*100/nullif(coalesce(
            (select sum(aq.score) from exam_attempt_question aq where aq.attempt_id=a.id),
            (select sum(pq.score) from exam_paper_question pq where pq.paper_id=p.paper_id)),0))
            from exam_attempt a where a.plan_id=p.id and a.employee_id=ea.employee_id and a.published=true),
            case when (case when p.id=? then ? else coalesce(ea.window_ends_at,p.ends_at) end)<now() and not exists(select 1 from exam_attempt x where x.plan_id=p.id and x.employee_id=ea.employee_id) then 0 end) score_percent,
          (select count(*) from exam_attempt a where a.plan_id=p.id and a.employee_id=ea.employee_id and a.published=true) attempt_count,
          case when (case when p.id=? then ? else coalesce(ea.window_ends_at,p.ends_at) end)<now() then 1 else 0 end ended
        from exam_plan p
        join score_scheme_source_weight w on w.scheme_id=? and w.component_type='EXAM' and w.source_kind='PLAN' and w.source_id=p.id
        left join exam_assignment ea on ea.plan_id=p.id and ea.employee_id=?
        where p.status='PUBLISHED'
      ) t order by source_id
      """,moved,movedEnds,moved,movedEnds,scheme.get("id"),employeeId));
    rows.addAll(legacyExamRows(employeeId,scheme));
    return automaticAggregate(rows,scheme,"EXAM");
  }

  /** 方案（模板应用后的快照）为某个维度勾选的来源及其内部权重。 */
  private Map<String,BigDecimal> configuredSources(Map<String,Object> scheme,String component){
    Map<String,BigDecimal> configured=new LinkedHashMap<>();
    for(var row:db.queryForList("select source_kind,source_id,weight from score_scheme_source_weight where scheme_id=? and component_type=?",scheme.get("id"),component))
      configured.put(sourceCode(row),decimal(row,"weight"));
    return configured;
  }

  /**
   * 历史导入考试没有参考人安排，成绩直接来自 legacy_exam_result；已撤销批次与撤销版本不参与计分。
   * 勾选过但查无成绩且考试日期已过的场次按缺考记 0（未勾选的考试不会进入这里）。
   */
  private List<Map<String,Object>> legacyExamRows(Long employeeId,Map<String,Object> scheme){
    return db.queryForList("""
      select 'LEGACY' source_kind,x.id source_id,x.name source_name,
        coalesce(max(case when b.status='PUBLISHED' then coalesce(r.score,0)*100/nullif(x.max_score,0) end),
          case when x.exam_date<curdate() then 0 end) score_percent,
        case when max(case when b.status='PUBLISHED' then r.id end) is null and x.exam_date<curdate() then 1 else 0 end absent
      from legacy_exam x
      join score_scheme_source_weight w on w.scheme_id=? and w.component_type='EXAM' and w.source_kind='LEGACY' and w.source_id=x.id
      left join legacy_exam_result r on r.exam_id=x.id and r.employee_id=? and r.active=true
      left join history_import_batch b on b.id=r.batch_id
      where x.active=true
      group by x.id,x.name,x.exam_date
      order by x.id
      """,scheme.get("id"),employeeId);
  }
  private static BigDecimal maxScore(Map<String,Object> scheme,String component){BigDecimal value=decimal(scheme,component.toLowerCase(Locale.ROOT)+"_max_score");return value==null?new BigDecimal("100"):value;}

  /**
   * 定性维度的来源明细只放聚合口径（raw、板块均值、样本数、k、平衡后得分、提交进度），
   * 各评分人的四维明细走 /evaluation/qualitative/detail 且默认只返回本人那一条。
   */
  private void putQualitativeDetail(Map<String,Object> item,QualitativeScoreService.PeriodScore score,BigDecimal finalScore,Map<String,Object> scheme){
    if(score==null)return;
    item.put("rawScore",score.raw());
    item.put("classAverage",score.classAverage());
    item.put("sampleCount",score.sampleCount());
    item.put("adjustK",decimal(scheme,"qualitative_adjust_k"));
    item.put("balancedScore",finalScore);
    item.put("businessUnitId",score.businessUnitId());
    item.put("businessUnitName",QualitativeScoreService.unitLabel(score));
    item.put("submittedCount",score.submitted());
    item.put("requiredCount",score.required());
    item.put("pendingCount",Math.max(score.required()-score.submitted(),0));
    if(score.raw()==null)item.put("missingReason",score.required()==0?"系统未匹配到定性评价评分人，请在“评分人例外”中补充评分人":"定性评价尚无评分人提交");
  }

  /** 单个维度的算分结果：取值只依赖 `<code>_enabled/_weight/_max_score` 命名约定，不为具体维度写特例。 */
  record ComponentScore(String code,boolean enabled,BigDecimal weight,BigDecimal fullScore,BigDecimal score,BigDecimal normalized,BigDecimal contribution) {}

  /** 维度算分（月度与季度共用）：只遍历传入的维度，未启用的维度既不产生贡献也不计入缺项。 */
  static List<ComponentScore> componentScores(List<String> codes,Map<String,Object> scheme,Map<String,BigDecimal> scores,List<String> missing){
    List<ComponentScore> result=new ArrayList<>();
    for(String code:codes){
      String prefix=code.toLowerCase(Locale.ROOT);
      boolean enabled=bool(scheme.get(prefix+"_enabled"));
      BigDecimal weight=decimal(scheme,prefix+"_weight");
      BigDecimal fullScore=maxScore(scheme,code);
      BigDecimal score=scores.get(code);
      BigDecimal normalized=score==null?null:score.multiply(new BigDecimal("100")).divide(fullScore,8,RoundingMode.HALF_UP);
      BigDecimal contribution=enabled&&normalized!=null?normalized.multiply(weight).divide(new BigDecimal("100"),8,RoundingMode.HALF_UP):null;
      if(enabled&&score==null)missing.add(code);
      result.add(new ComponentScore(code,enabled,weight,fullScore,score,normalized,contribution));
    }
    return result;
  }
  private BigDecimal scalePercent(BigDecimal percent,BigDecimal fullScore){return percent==null?null:percent.multiply(fullScore).divide(new BigDecimal("100"),2,RoundingMode.HALF_UP);}
  static BigDecimal decimal(Map<String,Object> row, String key) { Object value = row.get(key); return value == null ? null : new BigDecimal(String.valueOf(value)); }
  private static Number number(Object value) { return (Number)value; }
  private static boolean bool(Object value) { return Boolean.TRUE.equals(value) || value instanceof Number n && n.intValue() != 0 || "true".equalsIgnoreCase(String.valueOf(value)); }
  private String toJson(Object value) { try { return json.writeValueAsString(value); } catch (JsonProcessingException e) { throw new IllegalStateException(e); } }

  record StationPeriod(Long stationId,String name,long days) {}
  private record ReviewerPlan(boolean explicit,Map<Long,String> reviewers) {}
  /** configured 表示方案里为这个自动维度勾选了至少一个来源（如考试场次），用于区分“未配置”与“未出分”。 */
  record SourceAggregate(BigDecimal score,List<Map<String,Object>> items,boolean configured) {}
  private record ManualAggregate(BigDecimal score,BigDecimal partialScore,List<Map<String,Object>> entries,int required,int submitted) {}
  private record StationAggregate(BigDecimal score,List<Map<String,Object>> entries,String mode,int required,int submitted) {}
  private record MonthlyCalculation(Long schemeId, Map<String,Object> detail, Map<String,BigDecimal> scores, BigDecimal bonus, BigDecimal deduction, BigDecimal finalScore, List<String> missing, String snapshot) {}
}
