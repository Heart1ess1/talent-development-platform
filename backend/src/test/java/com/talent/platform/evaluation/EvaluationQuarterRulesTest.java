package com.talent.platform.evaluation;

import com.talent.platform.common.BusinessException;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** 季度独立算分的规则层校验：权重、加扣分与截断。 */
class EvaluationQuarterRulesTest {
  @Test void quarterComponentWeightsMustAddUpToHundred() {
    assertDoesNotThrow(()->EvaluationRules.validateComponentWeights(List.of(
      new EvaluationRules.WeightedItem(true,new BigDecimal("40")),
      new EvaluationRules.WeightedItem(true,new BigDecimal("30")),
      new EvaluationRules.WeightedItem(true,new BigDecimal("20")),
      new EvaluationRules.WeightedItem(true,new BigDecimal("10")),
      new EvaluationRules.WeightedItem(false,BigDecimal.ZERO),
      new EvaluationRules.WeightedItem(false,BigDecimal.ZERO))));
    assertThrows(BusinessException.class,()->EvaluationRules.validateComponentWeights(List.of(
      new EvaluationRules.WeightedItem(true,new BigDecimal("60")),
      new EvaluationRules.WeightedItem(true,new BigDecimal("30")))));
  }

  @Test void quarterScoreAddsBonusAndDeductionAfterWeighting() {
    var scores=List.of(new EvaluationRules.WeightedScore(true,new BigDecimal("70"),new BigDecimal("80")),
      new EvaluationRules.WeightedScore(true,new BigDecimal("30"),new BigDecimal("90")));
    assertEquals(new BigDecimal("84.00"),EvaluationRules.finalScore(scores,new BigDecimal("4"),new BigDecimal("3")));
  }

  @Test void quarterScoreIsClampedBetweenZeroAndHundred() {
    var perfect=List.of(new EvaluationRules.WeightedScore(true,new BigDecimal("100"),new BigDecimal("100")));
    assertEquals(new BigDecimal("100.00"),EvaluationRules.finalScore(perfect,new BigDecimal("10"),BigDecimal.ZERO));
    var zero=List.of(new EvaluationRules.WeightedScore(true,new BigDecimal("100"),BigDecimal.ZERO));
    assertEquals(new BigDecimal("0.00"),EvaluationRules.finalScore(zero,BigDecimal.ZERO,new BigDecimal("10")));
  }

  @Test void quarterWithoutAnyEnabledComponentIsRejected() {
    assertThrows(BusinessException.class,()->EvaluationRules.validateComponentWeights(List.of(
      new EvaluationRules.WeightedItem(false,BigDecimal.ZERO))));
  }

  @Test void quarterKeysResolveToBoundaryMonths() {
    assertEquals(java.time.YearMonth.of(2026,1),EvaluationService.quarterStart("2026-Q1"));
    assertEquals(java.time.YearMonth.of(2026,3),EvaluationService.quarterEnd("2026-Q1"));
    assertEquals(java.time.YearMonth.of(2026,4),EvaluationService.quarterStart("2026-Q2"));
    assertEquals("2026-Q4",EvaluationService.quarterKey(java.time.YearMonth.of(2026,12)));
    assertThrows(BusinessException.class,()->EvaluationService.quarterStart("2026-05"));
  }
}
