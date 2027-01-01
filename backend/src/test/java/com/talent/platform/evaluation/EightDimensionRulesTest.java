package com.talent.platform.evaluation;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 评价维度规则：八维为基线，定性评价（第九维）只在方案启用时进入口径。 */
class EightDimensionRulesTest {
  @Test void eightDimensionsFollowBusinessOrder(){
    assertEquals(List.of("EXAM","TASK","STATION","SKILL_MENTOR","TECH_MANAGER","AREA_MANAGER","CLASS_TEACHER","DEFENSE"),EvaluationService.BASE_COMPONENTS);
  }

  @Test void nineDimensionsInsertQualitativeBetweenClassTeacherAndDefense(){
    assertEquals(List.of("EXAM","TASK","STATION","SKILL_MENTOR","TECH_MANAGER","AREA_MANAGER","CLASS_TEACHER","QUALITATIVE","DEFENSE"),EvaluationService.EVALUATION_COMPONENTS);
  }

  @Test void allSchemesUseEightDimensionsRegardlessOfStoredVersion(){
    assertEquals(EvaluationService.BASE_COMPONENTS,EvaluationService.componentsOf(Map.of()));
    assertEquals(EvaluationService.BASE_COMPONENTS,EvaluationService.componentsOf(Map.of("dimension_version",1)));
    assertEquals(EvaluationService.BASE_COMPONENTS,EvaluationService.componentsOf(Map.of("dimension_version",2)));
    assertEquals(EvaluationService.BASE_COMPONENTS,EvaluationService.componentsOf(Map.of("dimension_version",2,"qualitative_enabled",false)));
    assertEquals(EvaluationService.EVALUATION_COMPONENTS,EvaluationService.componentsOf(Map.of("dimension_version",2,"qualitative_enabled",true)));
  }

  @Test void onlyEightDimensionComponentsCanBeRecorded(){
    for(String code:EvaluationService.BASE_COMPONENTS)assertTrue(EvaluationService.supports(code),code);
    assertTrue(EvaluationService.supports("QUALITATIVE"));
    assertFalse(EvaluationService.supports("MENTOR"));
    assertFalse(EvaluationService.supports("TRAINING"));
    assertFalse(EvaluationService.supports("CLASS_TEACHER_UNKNOWN"));
  }
}
