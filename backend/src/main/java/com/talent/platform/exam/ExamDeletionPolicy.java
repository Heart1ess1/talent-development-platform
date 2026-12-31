package com.talent.platform.exam;

import java.util.List;

/**
 * 考试删除规则：先判定引用关系，再决定是否允许物理删除，避免误删历史成绩与评价口径。
 * 只判断“是否存在阻断删除的引用”，删除动作本身由 ExamController 在同一事务内完成。
 */
public final class ExamDeletionPolicy {
  private ExamDeletionPolicy(){}

  /**
   * @param status 考试计划状态，DRAFT 表示尚未发布
   * @param assignments 参考人员安排条数
   * @param attempts 作答（含成绩）记录条数
   * @param templateNames 引用该考试的未删除评价模板名称
   * @param schemeNames 引用该考试的未删除评分方案名称
   * @return 阻断删除的中文原因；null 表示可以删除
   */
  public static String blockingReason(String examName,String status,int assignments,int attempts,List<String> templateNames,List<String> schemeNames){
    if(attempts>0)return "考试「"+examName+"」已有 "+attempts+" 条作答或成绩记录，不能删除；如需下线请保留考试并调整考试时限";
    if(!templateNames.isEmpty())return "考试「"+examName+"」已被评价模板「"+String.join("、",templateNames)+"」引用，不能删除；请先在模板中移除该考试";
    if(!schemeNames.isEmpty())return "考试「"+examName+"」已被评分方案「"+String.join("、",schemeNames)+"」引用，不能删除；请先在方案中移除该考试";
    if(!"DRAFT".equals(status)&&assignments>0)return "考试「"+examName+"」已发布并安排了 "+assignments+" 名参考人员，不能删除；如确需清理请先确认参考安排已作废";
    return null;
  }
}
