package com.talent.platform.evaluation;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;

/**
 * 缺项与豁免的统一口径：结果页标注、绩效预览、逐份发布共用同一判定，
 * 避免出现「预览拦截、逐份发布放行」这类口径分歧。
 * <p>规则只有两条：缺项为空即完整；有缺项时必须同时提供豁免原因与人工核定总分。
 */
public final class EvaluationWaiverRules {
  /** 缺项未豁免时对外统一的提示文案（预览阻断消息与发布异常都使用它）。 */
  public static final String BLOCKER="存在缺失评分，必须填写豁免原因和人工核定总分";

  private EvaluationWaiverRules(){}

  public static List<String> missingItems(Object missing){
    String text=Objects.toString(missing,"").trim();
    return text.isEmpty()?List.of():Arrays.stream(text.split(",")).map(String::trim).filter(x->!x.isEmpty()).toList();
  }

  public static boolean complete(Object missing){return missingItems(missing).isEmpty();}

  public static boolean defenseMissing(Object missing){return missingItems(missing).contains("DEFENSE");}

  /**
   * 豁免核定分：新字段 waiver_score 优先；历史数据仍可能只写 revision_override_score（关联修订/月度核定）；
   * 已发布的成绩没有豁免字段时用 final_score 兜底，保证历史结果的口径不变。
   */
  public static BigDecimal waiverScore(BigDecimal waiverScore,BigDecimal revisionOverrideScore,Object status,BigDecimal finalScore){
    if(waiverScore!=null)return waiverScore;
    if(revisionOverrideScore!=null)return revisionOverrideScore;
    return "PUBLISHED".equals(String.valueOf(status))?finalScore:null;
  }

  /** 可发布判定：缺项为空，或者「豁免原因 + 核定分」齐备。 */
  public static boolean publishable(Object missing,String waiverReason,BigDecimal waiverScore){
    return complete(missing)||(waiverReason!=null&&!waiverReason.isBlank()&&waiverScore!=null);
  }

  /** 预览行使用：可发布返回 {@code null}，否则返回统一阻断文案。 */
  public static String blocker(Object missing,String waiverReason,BigDecimal waiverScore){
    return publishable(missing,waiverReason,waiverScore)?null:BLOCKER;
  }

  /** 缺项是否已按豁免口径核定（用于结果页与导出标注）。 */
  public static boolean waived(Object missing,String waiverReason,BigDecimal waiverScore){
    return !complete(missing)&&waiverReason!=null&&!waiverReason.isBlank()&&waiverScore!=null;
  }
}
