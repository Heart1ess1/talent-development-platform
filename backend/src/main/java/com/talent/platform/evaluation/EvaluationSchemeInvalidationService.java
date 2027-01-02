package com.talent.platform.evaluation;

import com.talent.platform.common.BusinessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * 方案失效联动（删除方案 / 重新应用方案），只处理占位与派生数据：
 * 1. 删除非草稿方案时，先拦下已有真实评分明细的方案（直接 409，不把已提交成绩一起作废）；
 *    没有明细的按级联失效：月度或季度评分任务置 CLOSED、评分人置 REMOVED、未发布的 score_summary 草稿清理；
 * 2. 重新应用或发布方案前，按「批次 + 周期类型 + 期间 + 板块」清理已删除方案留下的残留（同样先拦带明细的、再关闭任务、
 *    移出评分人、删占位任务行、清草稿），生产因此不需要人工写 SQL。
 * 已提交的打分明细（monthly_evaluation / quarter_evaluation / qualitative_review 及相关分数、标签）、
 * 已发布成绩快照（score_summary 的 PUBLISHED 版本）与审计日志一律不动。
 */
@Service
public class EvaluationSchemeInvalidationService {
  /**
   * 只认领「没有已发布成绩」且「员工所属板块在该期间没有别的在用方案」的任务：
   * 与 schemeFor 的取方案优先级（板块方案优先）同口径，避免动到其它板块仍在用的正常任务。
   */
  private static final String MONTH_GUARD = "\n"+"""
      and not exists(select 1 from score_summary pub where pub.employee_id=t.employee_id and pub.summary_type='MONTH' and pub.period_key=date_format(t.period_month,'%Y-%m') and pub.status='PUBLISHED')
      and not exists(select 1 from score_scheme live where live.status='PUBLISHED' and live.batch_id=e.batch_id and live.period_type='MONTH' and live.effective_month=? and live.business_unit_id is not null and live.business_unit_id=e.business_unit_id)
      """;
  private static final String QUARTER_GUARD = "\n"+"""
      and not exists(select 1 from score_summary pub where pub.employee_id=t.employee_id and pub.summary_type='QUARTER' and pub.period_key=t.period_key and pub.status='PUBLISHED')
      and not exists(select 1 from score_scheme live where live.status='PUBLISHED' and live.batch_id=e.batch_id and live.period_type='QUARTER' and live.effective_month=? and live.business_unit_id is not null and live.business_unit_id=e.business_unit_id)
      """;
  /**
   * 拦截判定只看「已发布成绩」：删除前方案自己还是 PUBLISHED，不能用上面那条「有在用方案就跳过」的守卫，
   * 否则会把要删的方案当成别的在用方案，永远数不出明细。
   */
  private static final String MONTH_PUBLISHED_GUARD = "\n"+"""
      and not exists(select 1 from score_summary pub where pub.employee_id=t.employee_id and pub.summary_type='MONTH' and pub.period_key=date_format(t.period_month,'%Y-%m') and pub.status='PUBLISHED')
      """;
  private static final String QUARTER_PUBLISHED_GUARD = "\n"+"""
      and not exists(select 1 from score_summary pub where pub.employee_id=t.employee_id and pub.summary_type='QUARTER' and pub.period_key=t.period_key and pub.status='PUBLISHED')
      """;
  /** 已有提交的任务只允许关闭，不允许删行：月度人工评分与定性打分都算「已提交明细」。 */
  private static final String MONTH_SUBMISSION_GUARD = "\n"+"""
      and not exists(select 1 from monthly_evaluation m where m.employee_id=t.employee_id and m.period_month=t.period_month and m.evaluator_type=t.component_type and m.scope_id=t.scope_id)
      and not exists(select 1 from qualitative_review q where q.task_type='MONTH' and q.task_id=t.id)
      """;
  private static final String QUARTER_SUBMISSION_GUARD = "\n"+"""
      and not exists(select 1 from quarter_evaluation q where q.employee_id=t.employee_id and q.period_key=t.period_key and q.evaluator_type=t.component_type and q.scope_id=t.scope_id)
      and not exists(select 1 from qualitative_review q where q.task_type='QUARTER' and q.task_id=t.id)
      """;
  /** 反过来只看「已有真实评分明细」的任务：删除方案与重新应用前都要先拦下这类数据，不能静默作废。 */
  private static final String MONTH_SUBMISSION_EXISTS = "\n"+"""
      and (exists(select 1 from monthly_evaluation m where m.employee_id=t.employee_id and m.period_month=t.period_month and m.evaluator_type=t.component_type and m.scope_id=t.scope_id)
        or exists(select 1 from qualitative_review q where q.task_type='MONTH' and q.task_id=t.id))
      """;
  private static final String QUARTER_SUBMISSION_EXISTS = "\n"+"""
      and (exists(select 1 from quarter_evaluation q where q.employee_id=t.employee_id and q.period_key=t.period_key and q.evaluator_type=t.component_type and q.scope_id=t.scope_id)
        or exists(select 1 from qualitative_review q where q.task_type='QUARTER' and q.task_id=t.id))
      """;
  private final JdbcTemplate db;

  public EvaluationSchemeInvalidationService(JdbcTemplate db){this.db=db;}

  /**
   * 删除方案前的拦截：该方案名下（未发布成绩、无其它在用方案）的任务只要已有真实打分明细就拒绝删除，
   * 避免把已提交的成绩一起作废；没有明细时照旧走级联失效。
   */
  public void requireNoSubmittedDetails(Map<String,Object> scheme){
    long batchId=((Number)scheme.get("batch_id")).longValue();
    String periodType=periodType(scheme.get("period_type"));
    LocalDate periodStart=periodStart(scheme);
    Long unit=businessUnitOf(scheme);
    int submitted="QUARTER".equals(periodType)?countSubmittedQuarterTasks(batchId,periodStart,unit):countSubmittedMonthTasks(batchId,periodStart,unit);
    if(submitted>0)throw new BusinessException(409,"该方案下已有 "+submitted+" 条评分明细，不能删除：删除会丢失已提交的成绩。如果只是方案配置需要调整，请保留本方案、重新应用模板生成新版本；确需作废请先让评分人修改或撤回这些评分后再删除。");
  }

  /** 删除非草稿方案后的级联失效：任务关闭、评分人移出、未发布草稿清理；返回被关闭的评分任务数。 */
  @Transactional
  public int invalidateDeletedScheme(Map<String,Object> scheme,long operator){
    long batchId=((Number)scheme.get("batch_id")).longValue();
    String periodType=periodType(scheme.get("period_type"));
    LocalDate periodStart=periodStart(scheme);
    Long unit=businessUnitOf(scheme);
    int tasks="QUARTER".equals(periodType)?closeQuarterTasks(batchId,periodStart,unit,operator):closeMonthTasks(batchId,periodStart,unit,operator);
    deleteUnpublishedDrafts(List.of(((Number)scheme.get("id")).longValue()));
    return tasks;
  }

  /**
   * 重新应用/发布方案前的兜底清理：该批次 + 周期类型 + 期间 + 板块下挂在已删除方案上的残留。
   * 残留里若还带着真实评分明细（历史数据）则拒绝继续，先让人确认；否则关闭任务、移出评分人、删占位任务行、清未发布草稿。
   */
  @Transactional
  public int purgeDeletedSchemeResidue(long batchId,String requestedPeriodType,LocalDate periodStart,Long unit,long operator){
    String periodType=periodType(requestedPeriodType);
    List<Long> deleted=db.queryForList("select id from score_scheme where status='DELETED' and batch_id=? and period_type=? and effective_month=? and business_unit_id <=> ? order by id",Long.class,batchId,periodType,periodStart,unit);
    if(deleted.isEmpty())return 0;
    int submitted="QUARTER".equals(periodType)?countSubmittedQuarterTasks(batchId,periodStart,unit):countSubmittedMonthTasks(batchId,periodStart,unit);
    if(submitted>0)throw new BusinessException(409,"该批次该期间「已删除方案」上仍有 "+submitted+" 条评分明细，不能直接重新应用：这些明细会失去归属。请先确认这些评分的处理方式（保留则不要重新应用，确需重来请先让评分人修改或撤回）后再试。");
    closeQuarterOrMonthTasks(batchId,periodType,periodStart,unit,operator);
    int purged="QUARTER".equals(periodType)?deleteQuarterTasks(batchId,periodStart,unit):deleteMonthTasks(batchId,periodStart,unit);
    deleteUnpublishedDrafts(deleted);
    return purged;
  }

  /** 方案所属周期的第一天：月度取生效月首日，季度取该季度首月首日；与发布、截止时间校验同一口径。 */
  public static LocalDate periodStart(Map<String,Object> scheme){
    Object effective=scheme.get("effective_month");
    LocalDate first;
    if(effective instanceof LocalDate date)first=date;
    else if(effective instanceof java.sql.Date date)first=date.toLocalDate();
    else if(effective instanceof LocalDateTime time)first=time.toLocalDate();
    else if(effective instanceof java.util.Date date)first=date.toInstant().atZone(java.time.ZoneId.systemDefault()).toLocalDate();
    else first=LocalDate.parse(String.valueOf(effective).substring(0,10));
    YearMonth month=YearMonth.from(first);
    if(!"QUARTER".equals(periodType(scheme.get("period_type"))))return month.atDay(1);
    Object quarter=scheme.get("effective_quarter");
    String key=quarter==null||String.valueOf(quarter).isBlank()?EvaluationService.quarterKey(month):String.valueOf(quarter);
    return EvaluationService.quarterStart(key).atDay(1);
  }

  private int closeMonthTasks(long batchId,LocalDate periodStart,Long unit,long operator){
    List<Object> args=new ArrayList<>();args.add(operator);args.add(periodStart);
    String scope=scope(batchId,unit,args);args.add(periodStart);
    int closed=db.update("update evaluation_rating_task t join employee e on e.id=t.employee_id set t.status='CLOSED',t.updated_by=? where t.status='ACTIVE' and t.period_month=?"+scope+MONTH_GUARD,args.toArray());
    List<Object> reviewerArgs=new ArrayList<>();reviewerArgs.add(periodStart);
    String reviewerScope=scope(batchId,unit,reviewerArgs);reviewerArgs.add(periodStart);
    db.update("update evaluation_rating_reviewer r join evaluation_rating_task t on t.id=r.task_id join employee e on e.id=t.employee_id set r.status='REMOVED',r.removed_at=now() where r.status='ACTIVE' and t.period_month=?"+reviewerScope+MONTH_GUARD,reviewerArgs.toArray());
    return closed;
  }

  private int closeQuarterTasks(long batchId,LocalDate periodStart,Long unit,long operator){
    String key=quarterKeyOf(periodStart);
    List<Object> args=new ArrayList<>();args.add(operator);args.add(key);
    String scope=scope(batchId,unit,args);args.add(periodStart);
    int closed=db.update("update evaluation_quarter_rating_task t join employee e on e.id=t.employee_id set t.status='CLOSED',t.updated_by=? where t.status='ACTIVE' and t.period_key=?"+scope+QUARTER_GUARD,args.toArray());
    List<Object> reviewerArgs=new ArrayList<>();reviewerArgs.add(key);
    String reviewerScope=scope(batchId,unit,reviewerArgs);reviewerArgs.add(periodStart);
    db.update("update evaluation_quarter_rating_reviewer r join evaluation_quarter_rating_task t on t.id=r.task_id join employee e on e.id=t.employee_id set r.status='REMOVED',r.removed_at=now() where r.status='ACTIVE' and t.period_key=?"+reviewerScope+QUARTER_GUARD,reviewerArgs.toArray());
    return closed;
  }

  /** 清理占位任务行（评分人随外键级联删除）；有任何提交明细的任务不在此列，只会在上一步被关闭。 */
  private int deleteMonthTasks(long batchId,LocalDate periodStart,Long unit){
    List<Object> args=new ArrayList<>();args.add(periodStart);
    String scope=scope(batchId,unit,args);args.add(periodStart);
    return db.update("delete t from evaluation_rating_task t join employee e on e.id=t.employee_id where t.period_month=?"+scope+MONTH_GUARD+MONTH_SUBMISSION_GUARD,args.toArray());
  }

  private int deleteQuarterTasks(long batchId,LocalDate periodStart,Long unit){
    List<Object> args=new ArrayList<>();args.add(quarterKeyOf(periodStart));
    String scope=scope(batchId,unit,args);args.add(periodStart);
    return db.update("delete t from evaluation_quarter_rating_task t join employee e on e.id=t.employee_id where t.period_key=?"+scope+QUARTER_GUARD+QUARTER_SUBMISSION_GUARD,args.toArray());
  }

  /** 清理后仍留在库里的旧任务：只可能是有提交明细、被刻意保留的那些。 */
  private int countSubmittedMonthTasks(long batchId,LocalDate periodStart,Long unit){
    List<Object> args=new ArrayList<>();args.add(periodStart);
    String scope=scope(batchId,unit,args);
    Integer submitted=db.queryForObject("select count(*) from evaluation_rating_task t join employee e on e.id=t.employee_id where t.period_month=?"+scope+MONTH_PUBLISHED_GUARD+MONTH_SUBMISSION_EXISTS,Integer.class,args.toArray());
    return submitted==null?0:submitted;
  }

  private int countSubmittedQuarterTasks(long batchId,LocalDate periodStart,Long unit){
    List<Object> args=new ArrayList<>();args.add(quarterKeyOf(periodStart));
    String scope=scope(batchId,unit,args);
    Integer submitted=db.queryForObject("select count(*) from evaluation_quarter_rating_task t join employee e on e.id=t.employee_id where t.period_key=?"+scope+QUARTER_PUBLISHED_GUARD+QUARTER_SUBMISSION_EXISTS,Integer.class,args.toArray());
    return submitted==null?0:submitted;
  }

  private void closeQuarterOrMonthTasks(long batchId,String periodType,LocalDate periodStart,Long unit,long operator){
    if("QUARTER".equals(periodType))closeQuarterTasks(batchId,periodStart,unit,operator);
    else closeMonthTasks(batchId,periodStart,unit,operator);
  }

  /** 只清理未发布的草稿版本：已发布成绩快照保留，审计日志不在本次清理范围。 */
  private int deleteUnpublishedDrafts(List<Long> schemeIds){
    if(schemeIds.isEmpty())return 0;
    String placeholders=String.join(",",Collections.nCopies(schemeIds.size(),"?"));
    return db.update("delete from score_summary where status<>'PUBLISHED' and scheme_id in ("+placeholders+")",schemeIds.toArray());
  }

  private String scope(long batchId,Long unit,List<Object> args){
    args.add(batchId);
    if(unit==null)return " and e.batch_id=?";
    args.add(unit);return " and e.batch_id=? and e.business_unit_id=?";
  }

  static String quarterKeyOf(LocalDate periodStart){return EvaluationService.quarterKey(YearMonth.from(periodStart));}

  private static String periodType(Object value){return "QUARTER".equals(String.valueOf(value))?"QUARTER":"MONTH";}

  private static Long businessUnitOf(Map<String,Object> scheme){Object value=scheme.get("business_unit_id");return value instanceof Number number?number.longValue():null;}
}
