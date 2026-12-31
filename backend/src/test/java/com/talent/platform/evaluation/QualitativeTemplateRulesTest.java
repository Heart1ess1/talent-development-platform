package com.talent.platform.evaluation;

import com.talent.platform.common.BusinessException;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * M2 模板侧定性评价校验：外层所选维度合计 100%、内层四维子权重合计 100%、角色冲突矩阵。
 * 未勾选定性评价时必须全部跳过，旧模板的保存行为与报错文案保持原样。
 */
class QualitativeTemplateRulesTest {

  // ---------- 外层：所选维度合计 100 ----------

  @Test void outerWeightsAcceptQualitativeWhenSelectedDimensionsSumToHundred(){
    assertDoesNotThrow(()->QualitativeTemplateRules.validateWeights(eight("80"),true,new BigDecimal("20")));
  }

  @Test void outerWeightsRejectNinetyNineWhenQualitativeIsCounted(){
    BusinessException error=assertThrows(BusinessException.class,()->QualitativeTemplateRules.validateWeights(eight("80"),true,new BigDecimal("19")));
    assertEquals(400,error.getCode());
    assertTrue(error.getMessage().contains("100"),error.getMessage());
  }

  @Test void outerWeightsRejectOneHundredOneWhenQualitativeIsCounted(){
    BusinessException error=assertThrows(BusinessException.class,()->QualitativeTemplateRules.validateWeights(eight("80"),true,new BigDecimal("21")));
    assertTrue(error.getMessage().contains("100"),error.getMessage());
  }

  @Test void disabledQualitativeKeepsTheLegacyEightDimensionRule(){
    assertDoesNotThrow(()->QualitativeTemplateRules.validateWeights(eight("100"),false,BigDecimal.ZERO));
    BusinessException error=assertThrows(BusinessException.class,()->QualitativeTemplateRules.validateWeights(eight("100"),false,new BigDecimal("20")));
    assertTrue(error.getMessage().contains("关闭项权重必须为0"),error.getMessage());
  }

  // ---------- 内层：四维子权重合计 100 ----------

  @Test void innerWeightsAcceptExactlyHundred(){
    assertDoesNotThrow(()->QualitativeTemplateRules.validateDimensions(dims("25","25","25","25")));
    assertDoesNotThrow(()->QualitativeTemplateRules.validateDimensions(dims("33.33","33.33","33.33","0.01")));
  }

  @Test void innerWeightsRejectNinetyNineAndOneHundredOne(){
    assertTrue(assertThrows(BusinessException.class,()->QualitativeTemplateRules.validateDimensions(dims("24","25","25","25"))).getMessage().contains("定性评价四项子权重合计必须为100%"));
    assertTrue(assertThrows(BusinessException.class,()->QualitativeTemplateRules.validateDimensions(dims("26","25","25","25"))).getMessage().contains("定性评价四项子权重合计必须为100%"));
  }

  @Test void innerWeightsRequireAllFourDimensions(){
    List<QualitativeTemplateRules.DimensionWeight> missing=new ArrayList<>(dims("25","25","25","25"));
    missing.remove(3);
    assertTrue(assertThrows(BusinessException.class,()->QualitativeTemplateRules.validateDimensions(missing)).getMessage().contains("请完整配置定性评价四项子权重"));
    assertTrue(assertThrows(BusinessException.class,()->QualitativeTemplateRules.validateDimensions(List.of())).getMessage().contains("请完整配置定性评价四项子权重"));
  }

  @Test void innerWeightsRejectZeroOverHundredUnknownAndDuplicated(){
    assertTrue(assertThrows(BusinessException.class,()->QualitativeTemplateRules.validateDimensions(dims("0","25","25","50"))).getMessage().contains("子权重必须大于0"));
    assertTrue(assertThrows(BusinessException.class,()->QualitativeTemplateRules.validateDimensions(dims("101","-1","0","0"))).getMessage().contains("子权重不能超过100%"));
    assertTrue(assertThrows(BusinessException.class,()->QualitativeTemplateRules.validateDimensions(List.of(new QualitativeTemplateRules.DimensionWeight("SAFETY",new BigDecimal("100"))))).getMessage().contains("四个子项"));
    List<QualitativeTemplateRules.DimensionWeight> duplicated=new ArrayList<>(dims("25","25","25","25"));
    duplicated.add(new QualitativeTemplateRules.DimensionWeight("PROFESSIONAL",new BigDecimal("0")));
    assertTrue(assertThrows(BusinessException.class,()->QualitativeTemplateRules.validateDimensions(duplicated)).getMessage().contains("不能重复配置"));
  }

  // ---------- 未勾选：一律不校验 ----------

  @Test void disabledQualitativeSkipsEveryInnerCheck(){
    assertDoesNotThrow(()->QualitativeTemplateRules.validate(false,List.of(),List.of(),Map.of("STATION",true),31,new BigDecimal("9")));
    assertDoesNotThrow(()->QualitativeTemplateRules.validate(false,dims("1","1","1","1"),List.of("UNKNOWN"),Map.of("STATION",true),null,null));
  }

  // ---------- 冲突矩阵 ----------

  @Test void conflictIsRejectedWhenRoleAndItsComponentAreBothEnabled(){
    BusinessException error=assertThrows(BusinessException.class,()->QualitativeTemplateRules.validate(true,dims("25","25","25","25"),List.of("STATION_MANAGER"),Map.of("STATION",true),10,BigDecimal.ONE));
    assertTrue(error.getMessage().contains("无法保存"),error.getMessage());
    assertTrue(error.getMessage().contains("站长 → 站长评价"),error.getMessage());
    assertTrue(error.getMessage().contains("请二选一"),error.getMessage());
  }

  @Test void everyConflictIsListedInOneMessage(){
    Map<String,Boolean> components=new LinkedHashMap<>();
    components.put("STATION",true);components.put("CLASS_TEACHER",true);
    BusinessException error=assertThrows(BusinessException.class,()->QualitativeTemplateRules.validate(true,dims("25","25","25","25"),List.of("STATION_MANAGER","AREA_MANAGER","TRAINING_ADMIN"),components,10,BigDecimal.ONE));
    assertTrue(error.getMessage().contains("站长 → 站长评价"),error.getMessage());
    assertTrue(error.getMessage().contains("培训管理员 → 班主任评价"),error.getMessage());
    assertFalse(error.getMessage().contains("区域经理 → 区域经理评价"),"未启用对应维度的角色不应报冲突");
  }

  @Test void legalCrossCombinationsAreNotBlocked(){
    // 八维启用站长评价，但定性没勾站长：允许。
    assertDoesNotThrow(()->QualitativeTemplateRules.validate(true,dims("25","25","25","25"),List.of("AREA_MANAGER"),Map.of("STATION",true),10,BigDecimal.ONE));
    // 定性勾了站长，但站长评价关闭：允许。
    assertDoesNotThrow(()->QualitativeTemplateRules.validate(true,dims("25","25","25","25"),List.of("STATION_MANAGER"),Map.of("STATION",false),10,BigDecimal.ONE));
    // 定性勾了站长，启用的是别的角色维度：允许。
    assertDoesNotThrow(()->QualitativeTemplateRules.validate(true,dims("25","25","25","25"),List.of("STATION_MANAGER"),Map.of("STATION",false,"AREA_MANAGER",true),10,BigDecimal.ONE));
    // 启用的维度与勾选的角色错位：允许。
    Map<String,Boolean> components=new LinkedHashMap<>();
    components.put("STATION",true);components.put("CLASS_TEACHER",true);
    assertDoesNotThrow(()->QualitativeTemplateRules.validate(true,dims("25","25","25","25"),List.of("SKILL_MENTOR","TECH_MANAGER"),components,10,BigDecimal.ONE));
  }

  // ---------- 角色与标量 ----------

  @Test void rolesMustBeOneOfTheFivePushRoles(){
    assertTrue(assertThrows(BusinessException.class,()->QualitativeTemplateRules.validateRoles(List.of())).getMessage().contains("至少需要勾选一个推送角色"));
    assertTrue(assertThrows(BusinessException.class,()->QualitativeTemplateRules.validateRoles(List.of("STATION_MANAGER","STATION_MANAGER"))).getMessage().contains("不能重复配置"));
    assertTrue(assertThrows(BusinessException.class,()->QualitativeTemplateRules.validateRoles(List.of("MENTOR"))).getMessage().contains("五类推送角色"));
  }

  @Test void dueDayAndAdjustKStayInRange(){
    assertDoesNotThrow(()->QualitativeTemplateRules.validateDueDay(null));
    assertDoesNotThrow(()->QualitativeTemplateRules.validateDueDay(1));
    assertDoesNotThrow(()->QualitativeTemplateRules.validateDueDay(28));
    assertTrue(assertThrows(BusinessException.class,()->QualitativeTemplateRules.validateDueDay(0)).getMessage().contains("1~28"));
    assertTrue(assertThrows(BusinessException.class,()->QualitativeTemplateRules.validateDueDay(29)).getMessage().contains("1~28"));
    assertDoesNotThrow(()->QualitativeTemplateRules.validateAdjustK(BigDecimal.ZERO));
    assertDoesNotThrow(()->QualitativeTemplateRules.validateAdjustK(BigDecimal.ONE));
    assertTrue(assertThrows(BusinessException.class,()->QualitativeTemplateRules.validateAdjustK(new BigDecimal("-0.01"))).getMessage().contains("0~1"));
    assertTrue(assertThrows(BusinessException.class,()->QualitativeTemplateRules.validateAdjustK(new BigDecimal("1.01"))).getMessage().contains("0~1"));
  }

  /** 八维清单：首项吃满给定权重，其余关闭且权重为 0（等价于旧模板的"所选维度合计"口径）。 */
  private static List<EvaluationRules.WeightedItem> eight(String firstWeight){
    List<EvaluationRules.WeightedItem> items=new ArrayList<>();
    items.add(new EvaluationRules.WeightedItem(true,new BigDecimal(firstWeight)));
    for(int i=1;i<8;i++)items.add(new EvaluationRules.WeightedItem(false,BigDecimal.ZERO));
    return items;
  }

  private static List<QualitativeTemplateRules.DimensionWeight> dims(String... weights){
    List<String> codes=QualitativeTemplateRules.dimensionCodes();
    List<QualitativeTemplateRules.DimensionWeight> items=new ArrayList<>();
    for(int i=0;i<weights.length;i++)items.add(new QualitativeTemplateRules.DimensionWeight(codes.get(i),new BigDecimal(weights[i])));
    return items;
  }
}
