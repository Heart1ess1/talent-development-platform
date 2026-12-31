package com.talent.platform.evaluation;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentMatchers;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** 考试成绩汇总：在线考试计划与历史导入考试合并计分，同 id 不同来源不得互相覆盖权重。 */
class EvaluationExamAggregateTest {
  private JdbcTemplate db;
  private EvaluationService service;
  private final Map<String, Object> scheme = Map.of("id", 9L, "exam_max_score", new BigDecimal("100"));
  private final LocalDate month = LocalDate.of(2026, 7, 1);

  @BeforeEach
  void setUp() {
    db = mock(JdbcTemplate.class);
    service = new EvaluationService(db, new ObjectMapper());
  }

  @Test
  void legacyExamScoreComesFromLegacyResultAndFillsRemainingWeight() {
    stubPlanRows();
    stubLegacyRows(legacyRow(16L, "售后上岗资质证考试（图纸默写）", "80"), legacyRow(17L, "售后上岗资质证考试（笔试）", null));
    stubWeights(weight("LEGACY", 16L, "100"));

    EvaluationService.SourceAggregate aggregate = service.examAggregate(7L, month, scheme, null);

    assertThat(aggregate.score()).isEqualByComparingTo("80.00");
    assertThat(aggregate.items()).hasSize(2);
    assertThat(aggregate.items().get(0))
        .containsEntry("sourceCode", "LEGACY:16")
        .containsEntry("status", "READY");
    assertThat(aggregate.items().get(1))
        .containsEntry("sourceCode", "LEGACY:17")
        .containsEntry("status", "IGNORED");
  }

  @Test
  void missingLegacyResultKeepsExamComponentPending() {
    stubPlanRows();
    stubLegacyRows(legacyRow(16L, "售后上岗资质证考试（图纸默写）", null));
    stubWeights();

    EvaluationService.SourceAggregate aggregate = service.examAggregate(7L, month, scheme, null);

    assertThat(aggregate.score()).isNull();
    assertThat(aggregate.items().get(0)).containsEntry("status", "PENDING");
  }

  @Test
  void sameIdFromPlanAndLegacyAreScoredSeparately() {
    stubPlanRows(planRow(16L, "测试", "90"));
    stubLegacyRows(legacyRow(16L, "售后上岗资质证考试（图纸默写）", "60"));
    stubWeights(weight("PLAN", 16L, "60"), weight("LEGACY", 16L, "40"));

    EvaluationService.SourceAggregate aggregate = service.examAggregate(7L, month, scheme, null);

    // 90×60% + 60×40% = 78：两个来源各自取自己的权重与成绩，不会因 id 撞号互相覆盖。
    assertThat(aggregate.score()).isEqualByComparingTo("78.00");
    assertThat(aggregate.items()).extracting(item -> item.get("sourceCode")).containsExactly("PLAN:16", "LEGACY:16");
  }

  private void stubPlanRows(Map<String, Object>... rows) {
    when(db.queryForList(startsWith("select 'PLAN' source_kind"), ArgumentMatchers.<Object>any(), ArgumentMatchers.<Object>any(), ArgumentMatchers.<Object>any(), ArgumentMatchers.<Object>any(), ArgumentMatchers.<Object>any(), ArgumentMatchers.<Object>any())).thenReturn(List.of(rows));
  }

  private void stubLegacyRows(Map<String, Object>... rows) {
    when(db.queryForList(startsWith("select 'LEGACY' source_kind"), ArgumentMatchers.<Object>any(), ArgumentMatchers.<Object>any())).thenReturn(List.of(rows));
  }

  private void stubWeights(Map<String, Object>... rows) {
    when(db.queryForList("select source_kind,source_id,weight from score_scheme_source_weight where scheme_id=? and component_type=?", 9L, "EXAM"))
        .thenReturn(List.of(rows));
  }

  private static Map<String, Object> planRow(Long id, String name, String percent) {
    var row = new LinkedHashMap<String, Object>();
    row.put("source_kind", "PLAN");
    row.put("source_id", id);
    row.put("source_name", name);
    row.put("score_percent", percent == null ? null : new BigDecimal(percent));
    return row;
  }

  private static Map<String, Object> legacyRow(Long id, String name, String percent) {
    var row = new LinkedHashMap<String, Object>();
    row.put("source_kind", "LEGACY");
    row.put("source_id", id);
    row.put("source_name", name);
    row.put("score_percent", percent == null ? null : new BigDecimal(percent));
    return row;
  }

  private static Map<String, Object> weight(String kind, Long id, String value) {
    return Map.of("source_kind", kind, "source_id", id, "weight", new BigDecimal(value));
  }
}
