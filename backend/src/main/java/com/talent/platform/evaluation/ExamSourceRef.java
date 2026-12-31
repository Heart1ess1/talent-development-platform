package com.talent.platform.evaluation;

import com.talent.platform.common.BusinessException;

import java.util.Locale;

/**
 * 考试来源标识：在线考试计划（exam_plan）与历史导入考试（legacy_exam）的 id 会撞号，
 * 必须带来源前缀区分，例如 PLAN:16 与 LEGACY:16 是两场不同的考试。
 * 已保存的旧模板只存纯数字 id，一律按 exam_plan 解析，保证既有考试权重不会被解析成历史导入考试。
 */
public record ExamSourceRef(String kind, Long id) {
  public static final String PLAN = "PLAN";
  public static final String LEGACY = "LEGACY";

  public ExamSourceRef {
    if (!PLAN.equals(kind) && !LEGACY.equals(kind)) throw new BusinessException(400, "不支持的考试来源：" + kind);
    if (id == null || id <= 0) throw new BusinessException(400, "考试来源缺少有效的考试 id");
  }

  /** 解析来源编码：PLAN:16、legacy:16 均合法；纯数字按 exam_plan 解析（旧数据兼容）。 */
  public static ExamSourceRef parse(Object value) {
    String text = value == null ? "" : String.valueOf(value).trim();
    if (text.isEmpty()) throw new BusinessException(400, "请选择考试来源");
    int at = text.lastIndexOf(':');
    if (at < 0) return new ExamSourceRef(PLAN, positiveId(text));
    String kind = text.substring(0, at).trim().toUpperCase(Locale.ROOT);
    return new ExamSourceRef(kind, positiveId(text.substring(at + 1).trim()));
  }

  /** 来源 + id 拼成权重表的逻辑编码，用于去重与前端回显；id 缺失时返回 null。 */
  public static String code(String kind, Number id) {
    if (id == null) return null;
    return (kind == null || kind.isBlank() ? PLAN : kind) + ":" + id;
  }

  public String code() {
    return code(kind, id);
  }

  private static long positiveId(String text) {
    try {
      long value = Long.parseLong(text);
      if (value <= 0) throw new NumberFormatException(text);
      return value;
    } catch (NumberFormatException error) {
      throw new BusinessException(400, "考试来源格式应为 PLAN:1 或 LEGACY:1，实际为：" + text);
    }
  }
}
