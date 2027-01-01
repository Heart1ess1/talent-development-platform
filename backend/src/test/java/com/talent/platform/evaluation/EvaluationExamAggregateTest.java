package com.talent.platform.evaluation;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentMatchers;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 考试维度取数：以方案里勾选的考试场次为准（不分月份），未勾选的考试成绩不参与，
 * 勾选过但缺考的场次按 0 分计入并在明细标注，不再把权重均分给其它场次。
 */
class EvaluationExamAggregateTest {
  private JdbcTemplate db;
  private EvaluationService service;
  private final Map<String, Object> scheme = Map.of("id", 9L, "exam_max_score", new BigDecimal("100"));

  @BeforeEach
  void setUp() {
    db = mock(JdbcTemplate.class);
    service = new EvaluationService(db, new ObjectMapper());
  }

  @Test
  void selectedExamIsScoredNoMatterItsScoreMonth() {
    // 只勾选一场历史导入考试：查询只按勾选的来源 id 取数，没有任何月份条件。
    stubWeights(weight("LEGACY", 16L, "100"));
    stubLegacyRows(legacyRow(16L, "售后上岗资质证考试（图纸默写）", "80"));

    EvaluationService.SourceAggregate aggregate = service.examAggregate(7L, scheme, null);

    assertThat(aggregate.score()).isEqualByComparingTo("80.00");
    assertThat(aggregate.configured()).isTrue();
    assertThat(aggregate.items()).extracting(item -> item.get("sourceCode")).containsExactly("LEGACY:16");
  }

  @Test
  void noSelectedExamKeepsComponentPendingInsteadOfZero() {
    stubWeights();

    EvaluationService.SourceAggregate aggregate = service.examAggregate(7L, scheme, null);

    // 一场都没选：不算 0 分，交给维度层判缺项并给出「方案未选择考试场次」。
    assertThat(aggregate.score()).isNull();
    assertThat(aggregate.items()).isEmpty();
    assertThat(aggregate.configured()).isFalse();
  }

  @Test
  void sameIdFromPlanAndLegacyAreScoredSeparately() {
    stubWeights(weight("PLAN", 16L, "60"), weight("LEGACY", 16L, "40"));
    stubPlanRows(planRow(16L, "测试", "90"));
    stubLegacyRows(legacyRow(16L, "售后上岗资质证考试（图纸默写）", "60"));

    EvaluationService.SourceAggregate aggregate = service.examAggregate(7L, scheme, null);

    // 90×60% + 60×40% = 78：两个来源各自取自己的权重与成绩，不会因 id 撞号互相覆盖。
    assertThat(aggregate.score()).isEqualByComparingTo("78.00");
    assertThat(aggregate.items()).extracting(item -> item.get("sourceCode")).containsExactlyInAnyOrder("PLAN:16", "LEGACY:16");
  }

  @Test
  void absentSelectedExamCountsAsZeroInsteadOfRedistributing() {
    // 勾选两场（60/40），员工没参加第二场：第二场按 0 分计入并标注缺考，不把 40% 均分给第一场。
    stubWeights(weight("PLAN", 1L, "60"), weight("PLAN", 2L, "40"));
    stubPlanRows(planRow(1L, "第一场", "90"), planRow(2L, "第二场", "0", true));

    EvaluationService.SourceAggregate aggregate = service.examAggregate(7L, scheme, null);

    assertThat(aggregate.score()).isEqualByComparingTo("54.00");
    assertThat(aggregate.items()).hasSize(2);
    assertThat(aggregate.items().get(1)).containsEntry("status", "ABSENT").containsEntry("note", "缺考，按 0 分计入");
  }

  /** 在线考试查询的实参顺序：改期预览的两个参数各出现两次、方案 id、员工 id。 */
  private void stubPlanRows(Map<String, Object>... rows) {
    when(db.queryForList(startsWith("select source_kind,source_id,source_name,score_percent"), ArgumentMatchers.<Object>any(), ArgumentMatchers.<Object>any(), ArgumentMatchers.<Object>any(), ArgumentMatchers.<Object>any(), ArgumentMatchers.<Object>any(), ArgumentMatchers.<Object>any()))
        .thenReturn(List.of(rows));
  }

  /** 历史导入考试查询的实参顺序：方案 id、员工 id。 */
  private void stubLegacyRows(Map<String, Object>... rows) {
    when(db.queryForList(startsWith("select 'LEGACY' source_kind"), ArgumentMatchers.<Object>any(), ArgumentMatchers.<Object>any())).thenReturn(List.of(rows));
  }

  private void stubWeights(Map<String, Object>... rows) {
    when(db.queryForList("select source_kind,source_id,weight from score_scheme_source_weight where scheme_id=? and component_type=?", 9L, "EXAM"))
        .thenReturn(List.of(rows));
  }

  private static Map<String, Object> planRow(Long id, String name, String percent) {
    return planRow(id, name, percent, false);
  }

  private static Map<String, Object> planRow(Long id, String name, String percent, boolean absent) {
    var row = new LinkedHashMap<String, Object>();
    row.put("source_kind", "PLAN");
    row.put("source_id", id);
    row.put("source_name", name);
    row.put("score_percent", percent == null ? null : new BigDecimal(percent));
    row.put("absent", absent ? 1 : 0);
    return row;
  }

  private static Map<String, Object> legacyRow(Long id, String name, String percent) {
    var row = new LinkedHashMap<String, Object>();
    row.put("source_kind", "LEGACY");
    row.put("source_id", id);
    row.put("source_name", name);
    row.put("score_percent", percent == null ? null : new BigDecimal(percent));
    row.put("absent", 0);
    return row;
  }

  private static Map<String, Object> weight(String kind, Long id, String value) {
    return Map.of("source_kind", kind, "source_id", id, "weight", new BigDecimal(value));
  }
}
