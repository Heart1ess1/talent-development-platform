package com.talent.platform.evaluation;

import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/** 考试月份归档：在线考试计划与历史导入考试都按各自的 score_month 归入 1-3、4-6、7-9、10-12 四档。 */
public final class ExamMonthBucket {
  public static final List<String> BUCKETS = List.of("1-3", "4-6", "7-9", "10-12");

  private ExamMonthBucket() {}

  /** 考试月份所属档位；没有考试月份返回 null。 */
  public static String of(Object scoreMonth) {
    LocalDate date = dateOf(scoreMonth);
    return date == null ? null : BUCKETS.get((date.getMonthValue() - 1) / 3);
  }

  /** 兼容 JdbcTemplate 可能返回的 LocalDate、java.sql.Date、Timestamp 与字符串。 */
  static LocalDate dateOf(Object value) {
    if (value == null) return null;
    if (value instanceof LocalDate date) return date;
    if (value instanceof LocalDateTime dateTime) return dateTime.toLocalDate();
    if (value instanceof java.sql.Date date) return date.toLocalDate();
    if (value instanceof Timestamp timestamp) return timestamp.toLocalDateTime().toLocalDate();
    String text = String.valueOf(value).trim();
    if (text.length() < 10) return null;
    try {
      return LocalDate.parse(text.substring(0, 10));
    } catch (RuntimeException ignored) {
      return null;
    }
  }
}
