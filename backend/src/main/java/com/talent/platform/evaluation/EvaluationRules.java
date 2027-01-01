package com.talent.platform.evaluation;

import com.talent.platform.common.BusinessException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

final class EvaluationRules {
  private EvaluationRules() {}

  record WeightedItem(boolean enabled, BigDecimal weight) {}
  record WeightedScore(boolean enabled, BigDecimal weight, BigDecimal score) {}
  /** 明细来源用来源编码标识（如 PLAN:16、LEGACY:16、TASK:5），避免不同来源 id 撞号后互相覆盖权重。 */
  record SourceScore(String sourceCode, BigDecimal scorePercent) {}
  record WeightedSource(String sourceCode, BigDecimal scorePercent, BigDecimal weight, BigDecimal contribution) {}

  static void validateComponentWeights(List<WeightedItem> items) {
    if (items.stream().noneMatch(WeightedItem::enabled)) throw new BusinessException(400, "至少启用一个评分项");
    BigDecimal total = BigDecimal.ZERO;
    for (WeightedItem item : items) {
      BigDecimal weight = item.weight() == null ? BigDecimal.ZERO : item.weight();
      if (item.enabled() && weight.compareTo(BigDecimal.ZERO) <= 0) throw new BusinessException(400, "启用项权重必须大于0");
      if (!item.enabled() && weight.compareTo(BigDecimal.ZERO) != 0) throw new BusinessException(400, "关闭项权重必须为0");
      total = total.add(weight);
    }
    if (total.compareTo(new BigDecimal("100")) != 0) throw new BusinessException(400, "启用项权重之和必须为100");
  }

  static void validateQuarterWeights(BigDecimal... weights) {
    BigDecimal total = BigDecimal.ZERO;
    for (BigDecimal weight : weights) {
      if (weight == null || weight.compareTo(BigDecimal.ZERO) <= 0) throw new BusinessException(400, "季度月份权重必须大于0");
      total = total.add(weight);
    }
    if (total.compareTo(new BigDecimal("100")) != 0) throw new BusinessException(400, "季度月份权重之和必须为100");
  }

  static void validateDefenseWeight(boolean enabled,BigDecimal weight){
    if(weight==null||weight.signum()<0||weight.compareTo(new BigDecimal("100"))>0||enabled&&weight.signum()==0||!enabled&&weight.signum()!=0)
      throw new BusinessException(400,"季度答辩启用时权重须大于0且不超过100%，关闭时须为0");
  }

  static void validateSourceWeights(Map<String,BigDecimal> weights) {
    BigDecimal total=BigDecimal.ZERO;
    for (var entry:weights.entrySet()) {
      if(entry.getKey()==null||entry.getKey().isBlank()||entry.getValue()==null||entry.getValue().compareTo(BigDecimal.ZERO)<=0)
        throw new BusinessException(400,"任务或考试明细权重必须大于0");
      total=total.add(entry.getValue());
    }
    if(total.compareTo(new BigDecimal("100"))>0)
      throw new BusinessException(400,"任务或考试已指定权重不能超过100%");
  }

  /**
   * 按方案勾选的内部权重加权：只接受方案里勾选过的来源，权重按勾选合计归一。
   * 未勾选的来源即使有成绩也不参与，也不会作为「未配置来源」去均分剩余权重（旧兜底路径已删除）。
   */
  static List<WeightedSource> weightedConfiguredSources(List<SourceScore> sources, Map<String,BigDecimal> configured) {
    var selected=sources.stream().filter(x->configured.containsKey(x.sourceCode())).toList();
    if(selected.isEmpty())return List.of();
    BigDecimal explicit=selected.stream().map(x->configured.get(x.sourceCode())).reduce(BigDecimal.ZERO,BigDecimal::add);
    var result=new ArrayList<WeightedSource>();
    for(SourceScore source:selected){
      BigDecimal weight=explicit.compareTo(BigDecimal.ZERO)>0
        ?configured.get(source.sourceCode()).multiply(new BigDecimal("100")).divide(explicit,8,RoundingMode.HALF_UP)
        :new BigDecimal("100").divide(BigDecimal.valueOf(selected.size()),8,RoundingMode.HALF_UP);
      BigDecimal contribution=source.scorePercent()==null||weight.compareTo(BigDecimal.ZERO)==0?null:
        source.scorePercent().multiply(weight).divide(new BigDecimal("100"),8,RoundingMode.HALF_UP);
      result.add(new WeightedSource(source.sourceCode(),source.scorePercent(),weight,contribution));
    }
    return result;
  }

  static BigDecimal weightedSourceScore(List<WeightedSource> sources) {
    if(sources.isEmpty())return null;
    BigDecimal total=BigDecimal.ZERO;
    for(WeightedSource source:sources){
      if(source.weight().compareTo(BigDecimal.ZERO)>0&&source.scorePercent()==null)return null;
      if(source.contribution()!=null)total=total.add(source.contribution());
    }
    return total.setScale(6,RoundingMode.HALF_UP);
  }

  static BigDecimal average(List<BigDecimal> scores) {
    if (scores.isEmpty()) return null;
    return scores.stream().reduce(BigDecimal.ZERO, BigDecimal::add)
      .divide(BigDecimal.valueOf(scores.size()), 2, RoundingMode.HALF_UP);
  }

  static BigDecimal completedAverage(List<BigDecimal> submittedScores, int reviewerCount) {
    if (reviewerCount <= 0 || submittedScores.size() != reviewerCount) return null;
    return average(submittedScores);
  }

  static BigDecimal finalScore(List<WeightedScore> items, BigDecimal bonus, BigDecimal deduction) {
    BigDecimal total=BigDecimal.ZERO;
    for(WeightedScore item:items){
      if(!item.enabled()) continue;
      if(item.score()==null) return null;
      total=total.add(item.score().multiply(item.weight()).divide(new BigDecimal("100"),8,RoundingMode.HALF_UP));
    }
    return total.add(bonus).subtract(deduction).max(BigDecimal.ZERO).min(new BigDecimal("100")).setScale(2,RoundingMode.HALF_UP);
  }
}
