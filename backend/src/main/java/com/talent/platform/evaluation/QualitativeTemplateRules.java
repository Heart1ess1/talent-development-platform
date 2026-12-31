package com.talent.platform.evaluation;

import com.talent.platform.common.BusinessException;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 定性评价（第九维）模板侧校验：两级权重 + 推送角色冲突矩阵。
 * <p>外层「所选维度合计 100%」沿用 {@link EvaluationRules#validateComponentWeights}，这里只负责把定性项并入同一份清单；
 * 内层四维子权重语义不同，独立校验。未勾选定性评价时全部跳过，旧模板的保存行为与报错文案逐字不变。
 */
final class QualitativeTemplateRules {
  private QualitativeTemplateRules(){}

  private static final Map<String,String> DIMENSION_LABELS;
  static {
    Map<String,String> labels=new LinkedHashMap<>();
    labels.put("PROFESSIONAL","专业技术");
    labels.put("SITE_SERVICE","现场服务");
    labels.put("INNOVATION","改善创新");
    labels.put("HSE","健康与安全管理");
    DIMENSION_LABELS=Collections.unmodifiableMap(labels);
  }

  /** 推送角色：code 落库，label 用于中文报错，conflictComponent 为同一批评分人对应的既有维度。 */
  record PushRole(String code,String label,String conflictComponent,String conflictComponentLabel){}

  static final List<PushRole> PUSH_ROLES=List.of(
    new PushRole("STATION_MANAGER","站长","STATION","站长评价"),
    new PushRole("AREA_MANAGER","区域经理","AREA_MANAGER","区域经理评价"),
    new PushRole("SKILL_MENTOR","技能导师","SKILL_MENTOR","技能导师评价"),
    new PushRole("TECH_MANAGER","技管导师","TECH_MANAGER","技管老师评价"),
    new PushRole("TRAINING_ADMIN","培训管理员","CLASS_TEACHER","班主任评价"));

  record DimensionWeight(String code,BigDecimal weight){}

  static List<String> dimensionCodes(){return List.of("PROFESSIONAL","SITE_SERVICE","INNOVATION","HSE");}
  static List<String> pushRoleCodes(){return PUSH_ROLES.stream().map(PushRole::code).toList();}
  static String dimensionLabel(String code){return DIMENSION_LABELS.getOrDefault(code,code);}
  static PushRole pushRole(String code){return PUSH_ROLES.stream().filter(x->x.code().equals(code)).findFirst().orElse(null);}

  static String normalizeDimensionCode(String value){return value==null?"":value.trim().toUpperCase(Locale.ROOT);}
  static String normalizeRoleCode(String value){return value==null?"":value.trim().toUpperCase(Locale.ROOT);}

  /** 外层权重：把定性评价并入八维同一份清单，仍由既有规则判定「启用项合计 100、关闭项权重为 0」。 */
  static void validateWeights(List<EvaluationRules.WeightedItem> components,boolean qualitativeEnabled,BigDecimal qualitativeWeight){
    List<EvaluationRules.WeightedItem> items=new ArrayList<>(components);
    items.add(new EvaluationRules.WeightedItem(qualitativeEnabled,qualitativeWeight==null?BigDecimal.ZERO:qualitativeWeight));
    EvaluationRules.validateComponentWeights(items);
  }

  /** 单次完整校验：未勾选定性评价时直接放行（旧模板行为不变）。 */
  static void validate(boolean qualitativeEnabled,List<DimensionWeight> dimensions,List<String> roles,Map<String,Boolean> componentEnabled,Integer dueDay,BigDecimal adjustK){
    if(!qualitativeEnabled)return;
    validateDueDay(dueDay);
    validateAdjustK(adjustK);
    validateDimensions(dimensions);
    validateRoles(roles);
    validateConflicts(roles,componentEnabled);
  }

  static void validateDueDay(Integer dueDay){
    if(dueDay!=null&&(dueDay<1||dueDay>28))throw new BusinessException(400,"定性评价截止日必须为 1~28 之间的整数（月度取当月第 N 日，季度取季末月第 N 日）");
  }

  static void validateAdjustK(BigDecimal adjustK){
    if(adjustK==null)return;
    if(adjustK.compareTo(BigDecimal.ZERO)<0||adjustK.compareTo(BigDecimal.ONE)>0)throw new BusinessException(400,"定性评价调整系数 k 必须在 0~1 之间，1 表示不做板块平衡修正");
  }

  /** 内层子权重：四维必须齐全、每项大于 0 且不超过 100、合计必须为 100。 */
  static void validateDimensions(List<DimensionWeight> dimensions){
    Map<String,BigDecimal> weights=new LinkedHashMap<>();
    for(DimensionWeight item:dimensions==null?List.<DimensionWeight>of():dimensions){
      String code=normalizeDimensionCode(item.code());
      if(!DIMENSION_LABELS.containsKey(code))throw new BusinessException(400,"定性评价只支持专业技术、现场服务、改善创新、健康与安全管理四个子项");
      if(weights.containsKey(code))throw new BusinessException(400,"定性评价「"+dimensionLabel(code)+"」子权重不能重复配置");
      BigDecimal weight=item.weight()==null?BigDecimal.ZERO:item.weight();
      if(weight.compareTo(BigDecimal.ZERO)<=0)throw new BusinessException(400,"定性评价「"+dimensionLabel(code)+"」子权重必须大于0");
      if(weight.compareTo(new BigDecimal("100"))>0)throw new BusinessException(400,"定性评价「"+dimensionLabel(code)+"」子权重不能超过100%");
      weights.put(code,weight);
    }
    for(String code:dimensionCodes())
      if(!weights.containsKey(code))throw new BusinessException(400,"请完整配置定性评价四项子权重：专业技术、现场服务、改善创新、健康与安全管理");
    BigDecimal total=weights.values().stream().reduce(BigDecimal.ZERO,BigDecimal::add);
    if(total.compareTo(new BigDecimal("100"))!=0)
      throw new BusinessException(400,"定性评价四项子权重合计必须为100%，当前 "+total.stripTrailingZeros().toPlainString()+"%");
  }

  /** 推送角色：至少一个、只允许五类、不可重复。 */
  static void validateRoles(List<String> roles){
    Set<String> chosen=new LinkedHashSet<>();
    for(String role:roles==null?List.<String>of():roles){
      String code=normalizeRoleCode(role);
      PushRole definition=pushRole(code);
      if(definition==null)throw new BusinessException(400,"定性评价只支持站长、区域经理、技能导师、技管导师、培训管理员五类推送角色");
      if(!chosen.add(code))throw new BusinessException(400,"定性评价推送角色「"+definition.label()+"」不能重复配置");
    }
    if(chosen.isEmpty())throw new BusinessException(400,"定性评价至少需要勾选一个推送角色，否则该维度没有评分人");
  }

  /** 冲突矩阵：定性勾选的角色不能与同一批评分人的既有维度同时启用；一次列出全部冲突。 */
  static void validateConflicts(List<String> roles,Map<String,Boolean> componentEnabled){
    Set<String> chosen=new LinkedHashSet<>();
    for(String role:roles==null?List.<String>of():roles)chosen.add(normalizeRoleCode(role));
    List<String> conflicts=new ArrayList<>();
    for(PushRole role:PUSH_ROLES){
      if(!chosen.contains(role.code()))continue;
      if(!Boolean.TRUE.equals(componentEnabled.get(role.conflictComponent())))continue;
      conflicts.add(role.label()+" → "+role.conflictComponentLabel());
    }
    if(conflicts.isEmpty())return;
    throw new BusinessException(400,"无法保存：定性评价勾选的推送角色与模板中同一批评分人的既有维度同时启用，同一名员工会被重复打分。\n"
      +"请二选一：① 关闭对应的既有维度；② 在定性评价中取消勾选对应角色。\n"
      +"当前冲突："+String.join("；",conflicts)+"。");
  }
}
