package com.talent.platform.evaluation;

import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 定性评价算分（M4）：raw = 已提交评分人总分的平均 → 板块均值 c → final = c + k×(raw − c)。
 * 板块取 employee.business_unit_id（与考试成绩排名同口径），为空归“未分配板块”。
 * 板块均值只统计本周期已产生 raw 的员工（含本人），未打分者不进分母：
 * N=1 时 c=raw、final=raw，k 自动失效；k=0 同板块同分；k=1 等于 raw。
 * 月度按 period_month、季度按 period_key 各自独立取数，互不复用。
 */
final class QualitativeScoreService {
  private QualitativeScoreService(){}

  public static final String UNASSIGNED_UNIT="未分配板块";

  /** 一名员工在一个周期内的定性评价聚合：raw 为空表示还没有评分人提交。 */
  record PeriodScore(long employeeId,Long businessUnitId,String businessUnitName,BigDecimal raw,BigDecimal classAverage,int sampleCount,int submitted,int required){}

  /** 周期内全部产生过定性评价任务的员工（含 0 提交的人）；月度传当月 1 日，季度传 2026-Q1 这类 period_key。 */
  static Map<Long,PeriodScore> periodScores(JdbcTemplate db,String taskType,Object period){
    boolean quarter="QUARTER".equalsIgnoreCase(taskType);
    String reviewType=quarter?"QUARTER":"MONTH";
    String taskTable=quarter?"evaluation_quarter_rating_task":"evaluation_rating_task";
    String reviewerTable=quarter?"evaluation_quarter_rating_reviewer":"evaluation_rating_reviewer";
    String periodColumn=quarter?"t.period_key":"t.period_month";
    var rows=db.queryForList("""
      select t.employee_id,e.business_unit_id,bu.name unit_name,
        (select avg(r.total_score) from qualitative_review r where r.task_type='%s' and r.task_id=t.id) raw_score,
        (select count(*) from qualitative_review r where r.task_type='%s' and r.task_id=t.id) submitted,
        (select count(*) from %s rv where rv.task_id=t.id and rv.status='ACTIVE') required
      from %s t
      join employee e on e.id=t.employee_id
      left join business_unit bu on bu.id=e.business_unit_id
      where t.component_type='QUALITATIVE' and %s=?
      order by t.id
      """.formatted(reviewType,reviewType,reviewerTable,taskTable,periodColumn),period);
    Map<Long,PeriodScore> raw=new LinkedHashMap<>();
    for(var row:rows){
      long employeeId=((Number)row.get("employee_id")).longValue();
      BigDecimal score=row.get("raw_score")==null?null:new BigDecimal(String.valueOf(row.get("raw_score"))).setScale(2,RoundingMode.HALF_UP);
      int submitted=((Number)row.get("submitted")).intValue();
      int required=((Number)row.get("required")).intValue();
      PeriodScore existing=raw.get(employeeId);
      // 同一员工同周期原则上只有一条 scope_id=0 的任务；历史数据有多条时保留已产生 raw 的那条。
      if(existing!=null&&(existing.raw()!=null||score==null))continue;
      raw.put(employeeId,new PeriodScore(employeeId,longOrNull(row.get("business_unit_id")),row.get("unit_name")==null?null:String.valueOf(row.get("unit_name")),score,null,0,submitted,required));
    }
    Map<Long,List<BigDecimal>> rawsByUnit=new HashMap<>();
    for(PeriodScore score:raw.values())if(score.raw()!=null)rawsByUnit.computeIfAbsent(score.businessUnitId(),ignored->new ArrayList<>()).add(score.raw());
    Map<Long,PeriodScore> result=new LinkedHashMap<>();
    for(PeriodScore score:raw.values()){
      List<BigDecimal> peers=rawsByUnit.getOrDefault(score.businessUnitId(),List.of());
      BigDecimal classAverage=score.raw()==null?null:EvaluationRules.average(peers);
      result.put(score.employeeId(),new PeriodScore(score.employeeId(),score.businessUnitId(),score.businessUnitName(),score.raw(),classAverage,peers.size(),score.submitted(),score.required()));
    }
    return result;
  }

  /** 板块平衡：凸组合，结果必然落在 0~100；2 位小数 HALF_UP。 */
  static BigDecimal balanceFinal(BigDecimal raw,BigDecimal classAverage,BigDecimal k){
    if(raw==null||classAverage==null)return null;
    BigDecimal factor=k==null?BigDecimal.ONE:k;
    return classAverage.add(factor.multiply(raw.subtract(classAverage))).setScale(2,RoundingMode.HALF_UP);
  }

  static String unitLabel(PeriodScore score){return score==null?null:score.businessUnitName()==null?UNASSIGNED_UNIT:score.businessUnitName();}

  private static Long longOrNull(Object value){return value instanceof Number number?number.longValue():null;}
}
