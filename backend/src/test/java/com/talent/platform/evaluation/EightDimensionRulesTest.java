package com.talent.platform.evaluation;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 评价维度规则：只保留八维口径。 */
class EightDimensionRulesTest {
  @Test void eightDimensionsFollowBusinessOrder(){
    assertEquals(List.of("EXAM","TASK","STATION","SKILL_MENTOR","TECH_MANAGER","AREA_MANAGER","CLASS_TEACHER","DEFENSE"),EvaluationService.EIGHT_COMPONENTS);
  }

  @Test void allSchemesUseEightDimensionsRegardlessOfStoredVersion(){
    assertEquals(EvaluationService.EIGHT_COMPONENTS,EvaluationService.componentsOf(Map.of()));
    assertEquals(EvaluationService.EIGHT_COMPONENTS,EvaluationService.componentsOf(Map.of("dimension_version",1)));
    assertEquals(EvaluationService.EIGHT_COMPONENTS,EvaluationService.componentsOf(Map.of("dimension_version",2)));
  }

  @Test void onlyEightDimensionComponentsCanBeRecorded(){
    for(String code:EvaluationService.EIGHT_COMPONENTS)assertTrue(EvaluationService.supports(code),code);
    assertFalse(EvaluationService.supports("MENTOR"));
    assertFalse(EvaluationService.supports("TRAINING"));
    assertFalse(EvaluationService.supports("CLASS_TEACHER_UNKNOWN"));
  }
}
