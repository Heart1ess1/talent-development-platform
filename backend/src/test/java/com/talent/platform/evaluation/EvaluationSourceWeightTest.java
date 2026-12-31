package com.talent.platform.evaluation;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.talent.platform.common.BusinessException;
import com.talent.platform.security.AuditService;
import com.talent.platform.security.CurrentUser;
import com.talent.platform.security.PermissionService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 考试权重保存口径：来源前缀解析、旧数据向后兼容、历史导入考试按 active 校验、回显带来源前缀。 */
class EvaluationSourceWeightTest {
  private JdbcTemplate db;
  private EvaluationController controller;

  @BeforeEach
  void setUp() {
    db = mock(JdbcTemplate.class);
    controller = new EvaluationController(db, mock(PermissionService.class), mock(AuditService.class),
        new EvaluationService(db, new ObjectMapper()), mock(EvaluationAssignmentService.class), new ObjectMapper());
    SecurityContextHolder.getContext().setAuthentication(
        new UsernamePasswordAuthenticationToken(new CurrentUser(9L, "admin", "管理员", "ADMIN", false), null, List.of()));
    when(db.queryForObject("select last_insert_id()", Long.class)).thenReturn(1L);
  }

  @AfterEach
  void clear() {
    SecurityContextHolder.clearContext();
  }

  @Test
  void legacyPlainNumericIdStillResolvesToOnlineExamPlan() {
    when(db.queryForObject("select count(*) from exam_plan where id=?", Integer.class, 16L)).thenReturn(1);

    controller.createTemplate(examTemplate(List.of(examWeight(16L, null, "20")), List.of()));

    // 保存校验与落库各解析一次，两次都只查 exam_plan，绝不落到 legacy_exam。
    verify(db, times(2)).queryForObject("select count(*) from exam_plan where id=?", Integer.class, 16L);
    verify(db, never()).queryForObject(startsWith("select count(*) from legacy_exam"), eq(Integer.class), any());
    verify(db).update(startsWith("insert into evaluation_template_source_weight"), eq(1L), eq("PLAN"), eq(16L), eq(new BigDecimal("20")));
  }

  @Test
  void legacyImportedExamIsAcceptedWithItsOwnKind() {
    when(db.queryForObject("select count(*) from legacy_exam where id=? and active=true", Integer.class, 16L)).thenReturn(1);

    controller.createTemplate(examTemplate(List.of(examWeight(null, "LEGACY:16", "20")), List.of()));

    verify(db).update(startsWith("insert into evaluation_template_source_weight"), eq(1L), eq("LEGACY"), eq(16L), eq(new BigDecimal("20")));
  }

  @Test
  void sameIdFromBothSourcesCanCoexist() {
    when(db.queryForObject("select count(*) from exam_plan where id=?", Integer.class, 16L)).thenReturn(1);
    when(db.queryForObject("select count(*) from legacy_exam where id=? and active=true", Integer.class, 16L)).thenReturn(1);

    controller.createTemplate(examTemplate(List.of(examWeight(null, "PLAN:16", "20"), examWeight(null, "LEGACY:16", "20")), List.of()));

    verify(db).update(startsWith("insert into evaluation_template_source_weight"), eq(1L), eq("PLAN"), eq(16L), eq(new BigDecimal("20")));
    verify(db).update(startsWith("insert into evaluation_template_source_weight"), eq(1L), eq("LEGACY"), eq(16L), eq(new BigDecimal("20")));
  }

  @Test
  void revokedLegacyExamIsRejected() {
    when(db.queryForObject("select count(*) from legacy_exam where id=? and active=true", Integer.class, 16L)).thenReturn(0);

    assertThatThrownBy(() -> controller.createTemplate(examTemplate(List.of(examWeight(null, "LEGACY:16", "20")), List.of())))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("权重配置引用的任务或考试不存在");
    verify(db, never()).update(startsWith("insert into evaluation_template_source_weight"), eq(1L), any(), any(), any());
  }

  @Test
  void sourceCodeMustMatchSourceIdWhenBothProvided() {
    assertThatThrownBy(() -> controller.createTemplate(examTemplate(List.of(examWeight(17L, "LEGACY:16", "20")), List.of())))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("考试来源与考试 id 不一致");
  }

  @Test
  void duplicateSourceCodeIsRejected() {
    when(db.queryForObject("select count(*) from legacy_exam where id=? and active=true", Integer.class, 16L)).thenReturn(1);

    assertThatThrownBy(() -> controller.createTemplate(examTemplate(List.of(examWeight(null, "LEGACY:16", "20"), examWeight(null, "LEGACY:16", "30")), List.of())))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("同一任务或考试不能重复配置权重");
  }

  @Test
  void taskSourceWeightsKeepChallengeTaskValidation() {
    when(db.queryForObject("select count(*) from challenge_task where id=?", Integer.class, 5L)).thenReturn(1);

    controller.createTemplate(examTemplate(List.of(), List.of(new EvaluationController.SourceWeightRequest(5L, null, new BigDecimal("50")))));

    verify(db).update(startsWith("insert into evaluation_template_source_weight"), eq(1L), eq("TASK"), eq(5L), eq(new BigDecimal("50")));
  }

  @Test
  void savedWeightsAreReadBackWithSourcePrefixedCode() {
    when(db.queryForList(startsWith("select t.*"), eq(3L))).thenReturn(List.of(Map.of("id", 3L, "name", "模板")));
    var legacy = new LinkedHashMap<String, Object>();
    legacy.put("sourceKind", "LEGACY");
    legacy.put("sourceId", 16L);
    legacy.put("weight", new BigDecimal("40"));
    legacy.put("sourceName", "售后上岗资质证考试（图纸默写）");
    when(db.queryForList(startsWith("select w.source_kind"), eq(3L), eq("EXAM"))).thenReturn(List.of(legacy));
    when(db.queryForList(startsWith("select w.source_kind"), eq(3L), eq("TASK"))).thenReturn(List.of());

    Map<String, Object> detail = controller.template(3L).data();

    @SuppressWarnings("unchecked") List<Map<String, Object>> weights = (List<Map<String, Object>>) detail.get("examSourceWeights");
    assertThat(weights).hasSize(1);
    assertThat(weights.get(0).get("sourceCode")).isEqualTo("LEGACY:16");
    assertThat(weights.get(0).get("sourceName")).isEqualTo("售后上岗资质证考试（图纸默写）");
  }

  private static EvaluationController.SourceWeightRequest examWeight(Long sourceId, String sourceCode, String weight) {
    return new EvaluationController.SourceWeightRequest(sourceId, sourceCode, new BigDecimal(weight));
  }

  private static EvaluationController.TemplateRequest examTemplate(List<EvaluationController.SourceWeightRequest> examWeights,
                                                                  List<EvaluationController.SourceWeightRequest> taskWeights) {
    BigDecimal zero = new BigDecimal("0"), hundred = new BigDecimal("100"), ten = new BigDecimal("10");
    return new EvaluationController.TemplateRequest("考试来源模板", null,
        true, hundred, hundred,
        false, zero, hundred,
        false, zero, hundred, "AUTO_BY_DAYS",
        false, zero, hundred,
        null, null, null,
        ten, ten,
        examWeights, taskWeights, "MONTH",
        ten, ten,
        false, zero, hundred,
        false, zero, hundred,
        false, zero, hundred,
        false, zero, hundred,
        false, zero, hundred, new BigDecimal("1.00"), null, List.of(), List.of());
  }
}
