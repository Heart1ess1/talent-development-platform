package com.talent.platform.evaluation;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * M1 硬性回归：定性评价（第九维）接入后，未启用该维度的旧模板/旧方案必须逐字不变。
 * 用例取自「同一个月、同一名员工」的八维测算：旧方案快照（V76 及以前的列）与 V79 迁移后的同一份快照分别算一遍，
 * 维度清单、每维归一化分、加权贡献、缺项清单与 final_score 必须完全一致。
 */
class QualitativeDimensionM1Test {
  /** 改造前的八维方案快照：没有 qualitative_* 字段（V76 及以前）。 */
  private static Map<String,Object> legacyScheme(){
    Map<String,Object> scheme=new LinkedHashMap<>();
    scheme.put("dimension_version",2);
    put(scheme,"exam",true,"20.00","100.00");
    put(scheme,"task",true,"20.00","100.00");
    put(scheme,"station",true,"20.00","100.00");
    put(scheme,"skill_mentor",true,"10.00","100.00");
    put(scheme,"tech_manager",true,"10.00","100.00");
    put(scheme,"area_manager",true,"20.00","100.00");
    put(scheme,"class_teacher",false,"0","100.00");
    put(scheme,"defense",false,"0","100.00");
    scheme.put("bonus_cap",new BigDecimal("10.00"));
    scheme.put("deduction_cap",new BigDecimal("10.00"));
    return scheme;
  }

  /** V79 迁移后的同一份方案：新列全部取迁移默认值（未启用/0/100/1.00/无截止日）。 */
  private static Map<String,Object> migratedScheme(){
    Map<String,Object> scheme=new LinkedHashMap<>(legacyScheme());
    scheme.put("qualitative_enabled",false);
    scheme.put("qualitative_weight",new BigDecimal("0.00"));
    scheme.put("qualitative_max_score",new BigDecimal("100.00"));
    scheme.put("qualitative_adjust_k",new BigDecimal("1.00"));
    scheme.put("qualitative_due_day",null);
    return scheme;
  }

  /** 同月同人：八个维度都已交齐的原始分（百分制）。 */
  private static Map<String,BigDecimal> submittedScores(){
    Map<String,BigDecimal> scores=new LinkedHashMap<>();
    scores.put("EXAM",new BigDecimal("90"));
    scores.put("TASK",new BigDecimal("80"));
    scores.put("STATION",new BigDecimal("70"));
    scores.put("SKILL_MENTOR",new BigDecimal("80"));
    scores.put("TECH_MANAGER",new BigDecimal("90"));
    scores.put("AREA_MANAGER",new BigDecimal("70"));
    return scores;
  }

  @Test void legacySchemeKeepsTheEightDimensionBaselineScore(){
    List<String> missing=new ArrayList<>();
    List<EvaluationService.ComponentScore> scored=EvaluationService.componentScores(EvaluationService.componentsOf(legacyScheme()),legacyScheme(),submittedScores(),missing);
    assertEquals(8,scored.size());
    assertEquals(new BigDecimal("80.00"),finalScore(scored),()->"改造前基线分数应为 80.00，实际 "+finalScore(scored));
    assertTrue(missing.isEmpty());
  }

  @Test void migratedButDisabledSchemeProducesIdenticalScores(){
    List<String> legacyMissing=new ArrayList<>(),migratedMissing=new ArrayList<>();
    Map<String,Object> legacy=legacyScheme(),migrated=migratedScheme();
    List<EvaluationService.ComponentScore> legacyScored=EvaluationService.componentScores(EvaluationService.componentsOf(legacy),legacy,submittedScores(),legacyMissing);
    List<EvaluationService.ComponentScore> migratedScored=EvaluationService.componentScores(EvaluationService.componentsOf(migrated),migrated,submittedScores(),migratedMissing);

    assertEquals(legacyScored.toString(),migratedScored.toString(),"每个维度的启用状态、权重、满分、归一化分与加权贡献都必须逐字相同");
    assertEquals(legacyScored.stream().map(EvaluationService.ComponentScore::code).toList(),migratedScored.stream().map(EvaluationService.ComponentScore::code).toList());
    assertEquals(legacyMissing,migratedMissing);
    assertEquals(finalScore(legacyScored).toPlainString(),finalScore(migratedScored).toPlainString(),"未启用定性评价时 final_score 必须与改造前逐字一致");
    assertEquals("80.00",finalScore(migratedScored).toPlainString());
  }

  @Test void enabledQualitativeJoinsTheSameConventionBasedPipeline(){
    Map<String,Object> scheme=migratedScheme();
    scheme.put("qualitative_enabled",true);
    scheme.put("qualitative_weight",new BigDecimal("20.00"));
    scheme.put("area_manager_enabled",false);
    scheme.put("area_manager_weight",new BigDecimal("0.00"));
    Map<String,BigDecimal> scores=submittedScores();
    scores.remove("AREA_MANAGER");
    scores.put("QUALITATIVE",new BigDecimal("85"));

    List<String> missing=new ArrayList<>();
    List<EvaluationService.ComponentScore> scored=EvaluationService.componentScores(EvaluationService.componentsOf(scheme),scheme,scores,missing);
    assertEquals(9,scored.size());
    assertEquals("QUALITATIVE",scored.get(7).code());
    assertEquals("DEFENSE",scored.get(8).code());
    EvaluationService.ComponentScore qualitative=scored.get(7);
    assertEquals(0,qualitative.normalized().compareTo(new BigDecimal("85")));
    assertEquals(new BigDecimal("17.00000000"),qualitative.contribution());
    assertEquals(new BigDecimal("83.00"),finalScore(scored));
    assertTrue(missing.isEmpty());
  }

  @Test void enabledQualitativeWithoutAnyReviewBlocksTheFinalScoreAsMissingItem(){
    Map<String,Object> scheme=migratedScheme();
    scheme.put("qualitative_enabled",true);
    scheme.put("qualitative_weight",new BigDecimal("20.00"));
    scheme.put("area_manager_enabled",false);
    scheme.put("area_manager_weight",new BigDecimal("0.00"));
    Map<String,BigDecimal> scores=submittedScores();
    scores.remove("AREA_MANAGER");

    List<String> missing=new ArrayList<>();
    List<EvaluationService.ComponentScore> scored=EvaluationService.componentScores(EvaluationService.componentsOf(scheme),scheme,scores,missing);
    assertEquals(List.of("QUALITATIVE"),missing,"无人打分的定性评价必须走既有缺项流程");
    assertNull(finalScore(scored));
  }

  @Test void qualitativeFullScoreFollowsTheMaxScoreNamingConvention(){
    Map<String,Object> scheme=migratedScheme();
    scheme.put("qualitative_enabled",true);
    scheme.put("qualitative_weight",new BigDecimal("20.00"));
    scheme.put("qualitative_max_score",new BigDecimal("50.00"));
    scheme.put("area_manager_enabled",false);
    scheme.put("area_manager_weight",new BigDecimal("0.00"));
    Map<String,BigDecimal> scores=submittedScores();
    scores.remove("AREA_MANAGER");
    scores.put("QUALITATIVE",new BigDecimal("25"));

    List<String> missing=new ArrayList<>();
    List<EvaluationService.ComponentScore> scored=EvaluationService.componentScores(EvaluationService.componentsOf(scheme),scheme,scores,missing);
    EvaluationService.ComponentScore qualitative=scored.get(7);
    assertEquals(0,qualitative.normalized().compareTo(new BigDecimal("50")),"25/50 应归一为 50 分");
    assertEquals(new BigDecimal("50.00"),qualitative.fullScore());
    assertEquals(new BigDecimal("76.00"),finalScore(scored));
  }

  @Test void adjustKDoesNotEnterScoringUntilTheBalanceStage(){
    Map<String,Object> scheme=migratedScheme();
    scheme.put("qualitative_enabled",true);
    scheme.put("qualitative_weight",new BigDecimal("20.00"));
    scheme.put("area_manager_enabled",false);
    scheme.put("area_manager_weight",new BigDecimal("0.00"));
    scheme.put("qualitative_adjust_k",new BigDecimal("0.50"));
    Map<String,BigDecimal> scores=submittedScores();
    scores.remove("AREA_MANAGER");
    scores.put("QUALITATIVE",new BigDecimal("85"));

    List<String> missing=new ArrayList<>();
    List<EvaluationService.ComponentScore> scored=EvaluationService.componentScores(EvaluationService.componentsOf(scheme),scheme,scores,missing);
    assertEquals(new BigDecimal("83.00"),finalScore(scored),"M1 只接入维度本身，板块平衡（k）在后续阶段生效");
  }

  private static BigDecimal finalScore(List<EvaluationService.ComponentScore> scored){
    List<EvaluationRules.WeightedScore> weighted=scored.stream()
      .map(x->new EvaluationRules.WeightedScore(x.enabled(),x.weight(),x.normalized()))
      .toList();
    return EvaluationRules.finalScore(weighted,new BigDecimal("3"),new BigDecimal("2"));
  }

  private static void put(Map<String,Object> scheme,String code,boolean enabled,String weight,String maxScore){
    scheme.put(code+"_enabled",enabled);
    scheme.put(code+"_weight",new BigDecimal(weight));
    scheme.put(code+"_max_score",new BigDecimal(maxScore));
  }
}
