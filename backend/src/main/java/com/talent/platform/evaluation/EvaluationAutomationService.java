package com.talent.platform.evaluation;

import com.talent.platform.security.SecurityUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Date;
import java.time.YearMonth;
import java.util.Map;

/** 发布方案后的一次性联动：生成当期评价草稿与评分任务，全部走幂等写入。 */
@Service
public class EvaluationAutomationService {
  private final EvaluationService evaluation;
  private final EvaluationAssignmentService assignments;

  public EvaluationAutomationService(EvaluationService evaluation,EvaluationAssignmentService assignments){
    this.evaluation=evaluation;this.assignments=assignments;
  }

  @Transactional
  public int afterSchemePublished(Map<String,Object> scheme){
    Object effective=scheme.get("effective_month");
    if(effective==null)return 0;
    YearMonth start=effective instanceof Date date?YearMonth.from(date.toLocalDate()):YearMonth.parse(String.valueOf(effective).substring(0,7));
    long batchId=((Number)scheme.get("batch_id")).longValue();
    long operator=SecurityUtils.current().id();
    int created=0;
    // 不显式传截止时间：让评分任务按方案 due_at 取整场统一截止时刻，方案没配时由任务生成侧取周期最后一天 23:59:59 兜底。
    // 自动发布属于「自动生成」：方案 due_at 已过期时回落周期末并写告警，不阻断方案发布。
    if("QUARTER".equals(String.valueOf(scheme.get("period_type")))){
      String key=start.getYear()+"-Q"+((start.getMonthValue()-1)/3+1);
      created+=evaluation.generateQuarter(start.getYear(),(start.getMonthValue()-1)/3+1,batchId);
      created+=assignments.generateQuarter(key,null,operator,true);
    }else{
      created+=evaluation.generateMonth(start,batchId);
      created+=assignments.generateMonth(start,null,operator,true);
    }
    return created;
  }

  /** 定时兜底：按已发布方案补齐指定月份的草稿与评分任务，重复执行不产生重复数据。 */
  @Transactional
  public int ensureMonthAutomation(YearMonth month,long operator){
    int created=evaluation.generateMonth(month);
    created+=assignments.generateMonth(month,null,operator,true);
    return created;
  }

  @Transactional
  public void ensureDraftForScoring(Long employeeId,YearMonth month){evaluation.ensureMonthDraft(employeeId,month);}

  @Transactional
  public void ensureQuarterDraftForScoring(Long employeeId,String quarter){evaluation.ensureQuarterDraft(employeeId,quarter);}
}
