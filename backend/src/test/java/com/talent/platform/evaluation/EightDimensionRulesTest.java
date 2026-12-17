package com.talent.platform.evaluation;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 八维改造的规则层校验：维度顺序、旧六维兼容与班主任暂缓计分。 */
class EightDimensionRulesTest {
  @Test void eightDimensionsFollowBusinessOrder(){
    assertEquals(List.of("EXAM","TASK","STATION","SKILL_MENTOR","TECH_MANAGER","AREA_MANAGER","CLASS_TEACHER","DEFENSE"),EvaluationService.EIGHT_COMPONENTS);
  }

  @Test void legacySchemeStillUsesSixDimensions(){
    assertEquals(EvaluationService.COMPONENTS,EvaluationService.componentsOf(Map.of("dimension_version",1)));
    assertEquals(EvaluationService.COMPONENTS,EvaluationService.componentsOf(Map.of()));
    assertEquals(EvaluationService.COMPONENTS,EvaluationService.componentsOf(Map.of("dimension_version",0)));
    assertEquals(EvaluationService.EIGHT_COMPONENTS,EvaluationService.componentsOf(Map.of("dimension_version",2)));
  }

  @Test void classTeacherIsDeferredWhileOtherDimensionsStaySupported(){
    assertTrue(EvaluationService.deferred("CLASS_TEACHER"));
    assertFalse(EvaluationService.deferred("SKILL_MENTOR"));
    assertFalse(EvaluationService.deferred("TECH_MANAGER"));
    assertTrue(EvaluationService.supports("AREA_MANAGER"));
    assertTrue(EvaluationService.supports("SKILL_MENTOR"));
    assertTrue(EvaluationService.supports("TRAINING"));
    assertFalse(EvaluationService.supports("CLASS_TEACHER_UNKNOWN"));
  }
}
