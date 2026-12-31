package com.talent.platform.master;

import java.util.List;
import java.util.Locale;

/**
 * 定性评价画像标签的两个字典类型（方案 §7）。
 * 标签数据仍存 dictionary_item，正/反向各一个 type_code；这里只固化类型码与方向映射，
 * 避免打分、维护、画像三处各写一遍字符串常量。
 */
public final class QualitativeTagDictionary {
  public static final String POSITIVE="POSITIVE",NEGATIVE="NEGATIVE";
  public static final String POSITIVE_TYPE="QUALITATIVE_POSITIVE_TAG",NEGATIVE_TYPE="QUALITATIVE_NEGATIVE_TAG";
  public static final List<String> TYPES=List.of(POSITIVE_TYPE,NEGATIVE_TYPE);
  /** 单次提交时每个方向最多可选标签数。 */
  public static final int MAX_PER_KIND=5;

  private QualitativeTagDictionary(){}

  /** 方向码 → 字典类型码；不认识的方向返回 null。 */
  public static String typeCode(String kind){
    if(kind==null)return null;
    return switch(kind.trim().toUpperCase(Locale.ROOT)){case POSITIVE->POSITIVE_TYPE;case NEGATIVE->NEGATIVE_TYPE;default->null;};
  }

  /** 字典类型码 → 方向码；不是定性标签类型返回 null。 */
  public static String kind(String typeCode){
    if(typeCode==null)return null;
    return switch(typeCode.trim().toUpperCase(Locale.ROOT)){case POSITIVE_TYPE->POSITIVE;case NEGATIVE_TYPE->NEGATIVE;default->null;};
  }

  public static boolean isTagType(String typeCode){return kind(typeCode)!=null;}
}
