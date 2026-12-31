package com.talent.platform.evaluation;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;

/** 考试月份归档边界：1-3、4-6、7-9、10-12 四档，跨档不能串。 */
class ExamMonthBucketTest {
  @Test
  void archivesBoundaryMonthsIntoTheirOwnBucket() {
    assertThat(ExamMonthBucket.of(LocalDate.of(2026, 1, 1))).isEqualTo("1-3");
    assertThat(ExamMonthBucket.of(LocalDate.of(2026, 3, 31))).isEqualTo("1-3");
    assertThat(ExamMonthBucket.of(LocalDate.of(2026, 4, 1))).isEqualTo("4-6");
    assertThat(ExamMonthBucket.of(LocalDate.of(2026, 6, 30))).isEqualTo("4-6");
    assertThat(ExamMonthBucket.of(LocalDate.of(2026, 7, 1))).isEqualTo("7-9");
    assertThat(ExamMonthBucket.of(LocalDate.of(2026, 9, 30))).isEqualTo("7-9");
    assertThat(ExamMonthBucket.of(LocalDate.of(2026, 10, 1))).isEqualTo("10-12");
    assertThat(ExamMonthBucket.of(LocalDate.of(2026, 12, 31))).isEqualTo("10-12");
  }

  @Test
  void acceptsDatabaseDateRepresentations() {
    assertThat(ExamMonthBucket.of(java.sql.Date.valueOf("2024-06-15"))).isEqualTo("4-6");
    assertThat(ExamMonthBucket.of(LocalDateTime.of(2024, 11, 3, 8, 0))).isEqualTo("10-12");
    assertThat(ExamMonthBucket.of("2024-02-29 00:00:00")).isEqualTo("1-3");
    assertThat(ExamMonthBucket.of("2024-02-29")).isEqualTo("1-3");
  }

  @Test
  void returnsNullWhenMonthIsMissingOrUnreadable() {
    assertThat(ExamMonthBucket.of(null)).isNull();
    assertThat(ExamMonthBucket.of("")).isNull();
    assertThat(ExamMonthBucket.of("2026-13")).isNull();
    assertThat(ExamMonthBucket.of("不是日期")).isNull();
  }

  @Test
  void bucketOrderIsStableForFrontendFiltering() {
    assertThat(ExamMonthBucket.BUCKETS).containsExactly("1-3", "4-6", "7-9", "10-12");
  }
}
