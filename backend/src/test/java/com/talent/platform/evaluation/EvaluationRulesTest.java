package com.talent.platform.evaluation;

import com.talent.platform.common.BusinessException;
import org.junit.jupiter.api.Test;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;

class EvaluationRulesTest {
  @Test void quarterlyDefenseWeightIsIndependentOfMonthlyWeights(){
    assertDoesNotThrow(()->EvaluationRules.validateDefenseWeight(true,d("20")));
    assertDoesNotThrow(()->EvaluationRules.validateDefenseWeight(false,d("0")));
    assertThrows(BusinessException.class,()->EvaluationRules.validateDefenseWeight(true,d("0")));
    assertThrows(BusinessException.class,()->EvaluationRules.validateDefenseWeight(true,d("100.01")));
    assertThrows(BusinessException.class,()->EvaluationRules.validateDefenseWeight(false,d("20")));
  }
  @Test void enabledWeightsMustTotalOneHundred() {
    assertDoesNotThrow(() -> EvaluationRules.validateComponentWeights(List.of(
      item(true,"40"),item(false,"0"),item(true,"60"))));
    assertThrows(BusinessException.class, () -> EvaluationRules.validateComponentWeights(List.of(
      item(true,"40"),item(false,"10"),item(true,"50"))));
    assertThrows(BusinessException.class, () -> EvaluationRules.validateComponentWeights(List.of(
      item(false,"0"),item(false,"0"))));
  }

  @Test void enabledItemCannotHaveZeroWeight() {
    BusinessException error=assertThrows(BusinessException.class, () -> EvaluationRules.validateComponentWeights(List.of(
      item(true,"0"),item(true,"100"))));
    assertEquals(400,error.getCode());
  }

  @Test void quarterWeightsArePositiveAndTotalOneHundred() {
    assertDoesNotThrow(() -> EvaluationRules.validateQuarterWeights(d("33.33"),d("33.33"),d("33.34")));
    assertThrows(BusinessException.class, () -> EvaluationRules.validateQuarterWeights(d("0"),d("50"),d("50")));
    assertThrows(BusinessException.class, () -> EvaluationRules.validateQuarterWeights(d("30"),d("30"),d("30")));
  }

  @Test void disabledMissingItemIsIgnoredAndEnabledMissingItemBlocksResult() {
    assertEquals(d("85.00"),EvaluationRules.finalScore(List.of(
      score(true,"100","80"),score(false,"0",null)),d("10"),d("5")));
    assertNull(EvaluationRules.finalScore(List.of(
      score(true,"50","80"),score(true,"50",null)),d("0"),d("0")));
  }

  @Test void adjustmentsAreClampedToScoreBounds() {
    assertEquals(d("100.00"),EvaluationRules.finalScore(List.of(score(true,"100","98")),d("10"),d("0")));
    assertEquals(d("0.00"),EvaluationRules.finalScore(List.of(score(true,"100","2")),d("0"),d("10")));
  }

  @Test void unselectedSourcesAreIgnoredAndTakeNoWeight() {
    var weighted=EvaluationRules.weightedConfiguredSources(List.of(
      new EvaluationRules.SourceScore("PLAN:1",d("80")),
      new EvaluationRules.SourceScore("PLAN:2",d("90")),
      new EvaluationRules.SourceScore("PLAN:3",d("100"))
    ),Map.of("PLAN:1",d("50"),"PLAN:2",d("30")));

    // 只保留勾选的两场，按勾选合计归一；未勾选的 PLAN:3 既不取分也不分权重。
    assertEquals(2,weighted.size());
    assertEquals(0,d("62.5").compareTo(weighted.get(0).weight()));
    assertEquals(0,d("37.5").compareTo(weighted.get(1).weight()));
    assertEquals(d("83.75"),EvaluationRules.weightedSourceScore(weighted).setScale(2));
  }

  @Test void pendingSelectedSourceBlocksAutomaticComponent() {
    var weighted=EvaluationRules.weightedConfiguredSources(List.of(
      new EvaluationRules.SourceScore("PLAN:1",d("90")),
      new EvaluationRules.SourceScore("PLAN:2",null)
    ),Map.of("PLAN:1",d("50"),"PLAN:2",d("50")));
    assertNull(EvaluationRules.weightedSourceScore(weighted));
  }

  @Test void noConfiguredSourceProducesNoScore() {
    assertTrue(EvaluationRules.weightedConfiguredSources(List.of(new EvaluationRules.SourceScore("PLAN:1",d("90"))),Map.of()).isEmpty());
    assertNull(EvaluationRules.weightedSourceScore(List.of()));
  }

  @Test void configuredButMissingSourceDoesNotTakeWeight() {
    var weighted=EvaluationRules.weightedConfiguredSources(List.of(
      new EvaluationRules.SourceScore("PLAN:1",d("80"))
    ),Map.of("PLAN:1",d("40"),"PLAN:99",d("60")));
    assertEquals(0,d("100").compareTo(weighted.get(0).weight()));
    assertEquals(d("80.00"),EvaluationRules.weightedSourceScore(weighted).setScale(2));
  }

  @Test void multipleReviewersProduceOnlyAPartialAverageUntilEveryoneSubmits() {
    var submitted=List.of(d("80"),d("90"));
    assertEquals(d("85.00"),EvaluationRules.average(submitted));
    assertNull(EvaluationRules.completedAverage(submitted,3));
    assertEquals(d("85.00"),EvaluationRules.completedAverage(submitted,2));
    assertNull(EvaluationRules.completedAverage(List.of(),0));
  }

  private static EvaluationRules.WeightedItem item(boolean enabled,String weight){return new EvaluationRules.WeightedItem(enabled,d(weight));}
  private static EvaluationRules.WeightedScore score(boolean enabled,String weight,String score){return new EvaluationRules.WeightedScore(enabled,d(weight),score==null?null:d(score));}
  private static BigDecimal d(String value){return new BigDecimal(value);}
}
