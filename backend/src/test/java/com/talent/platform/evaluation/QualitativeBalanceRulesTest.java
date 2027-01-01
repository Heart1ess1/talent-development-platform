package com.talent.platform.evaluation;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 定性评价板块平衡口径（方案 §6.3）：final = 板块均值 c + k × (raw − c)。
 * k=1 等于 raw、k=0 同板块同分、板块只有 1 人有分时 final=raw；平衡后按满分归一再加权进综合分。
 */
class QualitativeBalanceRulesTest {
  private static BigDecimal d(String value){return new BigDecimal(value);}

  @Test void kZeroCollapsesEveryMemberOfTheSameUnit(){
    assertThat(QualitativeScoreService.balanceFinal(d("80.00"),d("87.50"),BigDecimal.ZERO)).isEqualByComparingTo("87.50");
    assertThat(QualitativeScoreService.balanceFinal(d("95.00"),d("87.50"),BigDecimal.ZERO)).isEqualByComparingTo("87.50");
  }

  @Test void kOneKeepsTheRawScore(){assertThat(QualitativeScoreService.balanceFinal(d("85.00"),d("87.50"),BigDecimal.ONE)).isEqualByComparingTo("85.00");}

  @Test void kBetweenZeroAndOneShrinksTowardsTheUnitAverage(){
    // 85 与 87.5 之间取 0.3：87.5 + 0.3×(85−87.5) = 86.75
    assertThat(QualitativeScoreService.balanceFinal(d("85.00"),d("87.50"),d("0.30"))).isEqualByComparingTo("86.75");
    assertThat(QualitativeScoreService.balanceFinal(d("90.00"),d("87.50"),d("0.30"))).isEqualByComparingTo("88.25");
  }

  @Test void singleEmployeeUnitMakesKIrrelevant(){
    for(String k:List.of("0","0.30","1"))assertThat(QualitativeScoreService.balanceFinal(d("77.00"),d("77.00"),d(k))).isEqualByComparingTo("77.00");
  }

  @Test void balanceStaysInsideZeroToHundred(){
    assertThat(QualitativeScoreService.balanceFinal(d("100.00"),d("60.00"),d("0.50"))).isEqualByComparingTo("80.00");
    assertThat(QualitativeScoreService.balanceFinal(d("0.00"),d("40.00"),d("0.50"))).isEqualByComparingTo("20.00");
  }

  @Test void missingRawOrAverageProducesNoScore(){
    assertThat(QualitativeScoreService.balanceFinal(null,d("87.50"),BigDecimal.ONE)).isNull();
    assertThat(QualitativeScoreService.balanceFinal(d("85.00"),null,BigDecimal.ONE)).isNull();
  }

  @Test void unitAverageIsThePlainAverageOfProducedRaws(){
    // 板块均值只统计已产生 raw 的员工：85 / 90 / 83 → 86.00（未打分者不进分母）
    assertThat(EvaluationRules.average(List.of(d("85.00"),d("90.00"),d("83.00")))).isEqualByComparingTo("86.00");
    assertThat(EvaluationRules.average(new ArrayList<>())).isNull();
  }

  @Test void balancedScoreIsNormalizedByFullScoreThenWeighted(){
    Map<String,Object> scheme=new LinkedHashMap<>();
    scheme.put("qualitative_enabled",true);scheme.put("qualitative_weight",new BigDecimal("20"));scheme.put("qualitative_max_score",new BigDecimal("100"));
    List<String> missing=new ArrayList<>();
    var component=EvaluationService.componentScores(List.of("QUALITATIVE"),scheme,Map.of("QUALITATIVE",d("86.75")),missing).get(0);
    assertThat(component.enabled()).isTrue();
    assertThat(component.normalized()).isEqualByComparingTo("86.75");
    assertThat(component.contribution()).isEqualByComparingTo("17.3500");
    assertThat(missing).isEmpty();
  }

  @Test void qualitativeMissingBlocksTheResultLikeEveryOtherEnabledComponent(){
    Map<String,Object> scheme=new LinkedHashMap<>();
    scheme.put("qualitative_enabled",true);scheme.put("qualitative_weight",new BigDecimal("100"));scheme.put("qualitative_max_score",new BigDecimal("100"));
    List<String> missing=new ArrayList<>();
    var component=EvaluationService.componentScores(List.of("QUALITATIVE"),scheme,new LinkedHashMap<>(),missing).get(0);
    assertThat(component.normalized()).isNull();
    assertThat(missing).containsExactly("QUALITATIVE");
  }
}
