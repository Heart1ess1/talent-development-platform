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
import java.time.YearMonth;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 考试 / 任务明细权重只属于「生成方案」这一步：
 * 模板不再校验、也不再落库这些明细（模板只有名称 + 周期类型 + 维度权重 + 四维子权重）；
 * 方案侧仍按来源（PLAN / LEGACY）分别校验存在性，历史导入考试只认 active=true。
 */
class EvaluationSourceWeightTest {
  private static final long TEMPLATE = 7L, SCHEME = 1L, BATCH = 3L;
  private static final YearMonth MONTH = YearMonth.of(2027, 8);

  private JdbcTemplate db;
  private EvaluationController controller;

  @BeforeEach
  void setUp() {
    db = mock(JdbcTemplate.class);
    controller = new EvaluationController(db, mock(PermissionService.class), mock(AuditService.class),
        new EvaluationService(db, new ObjectMapper()), mock(EvaluationAssignmentService.class), new ObjectMapper());
    // 生成方案前会先按「批次 + 期间 + 板块」清理已删除方案的残留（本桩没有删除方案，返回空即视为无残留）。
    org.springframework.test.util.ReflectionTestUtils.setField(controller,"invalidation",new EvaluationSchemeInvalidationService(db));
    SecurityContextHolder.getContext().setAuthentication(
        new UsernamePasswordAuthenticationToken(new CurrentUser(9L, "admin", "管理员", "ADMIN", false), null, List.of()));
    when(db.queryForObject("select last_insert_id()", Long.class)).thenReturn(SCHEME);
  }

  @AfterEach
  void clear() {
    SecurityContextHolder.clearContext();
  }

  @Test
  void templateNoLongerValidatesOrStoresSourceWeights() {
    controller.createTemplate(template());

    verify(db, never()).update(startsWith("insert into evaluation_template_source_weight"), any(), any(), any(), any());
    verify(db, never()).queryForObject(startsWith("select count(*) from exam_plan"), eq(Integer.class), any());
    verify(db, never()).queryForObject(startsWith("select count(*) from legacy_exam"), eq(Integer.class), any());
    verify(db, never()).queryForObject(startsWith("select count(*) from challenge_task"), eq(Integer.class), any());
    // 模板侧只剩四维子权重：未勾选定性时清空子表，不再写角色表。
    verify(db).update("delete from evaluation_template_qualitative_dimension where template_id=?", SCHEME);
    verify(db, never()).update(startsWith("insert into evaluation_template_qualitative_role"), any(), any(), any(), any());
  }

  @Test
  void applyKeepsResolvingPlainNumericIdToOnlineExamPlan() {
    when(db.queryForObject("select count(*) from exam_plan where id=?", Integer.class, 16L)).thenReturn(1);

    applyScheme(List.of(examWeight(16L, null, "20")), null);

    verify(db).queryForObject("select count(*) from exam_plan where id=?", Integer.class, 16L);
    verify(db, never()).queryForObject(startsWith("select count(*) from legacy_exam"), eq(Integer.class), any());
    verify(db).update(startsWith("insert into score_scheme_source_weight"), eq(SCHEME), eq("PLAN"), eq(16L), eq(new BigDecimal("20")));
  }

  @Test
  void applyAcceptsLegacyImportedExamWithItsOwnKind() {
    when(db.queryForObject("select count(*) from legacy_exam where id=? and active=true", Integer.class, 16L)).thenReturn(1);

    applyScheme(List.of(examWeight(null, "LEGACY:16", "20")), null);

    verify(db).update(startsWith("insert into score_scheme_source_weight"), eq(SCHEME), eq("LEGACY"), eq(16L), eq(new BigDecimal("20")));
  }

  @Test
  void applyRejectsRevokedLegacyExam() {
    when(db.queryForObject("select count(*) from legacy_exam where id=? and active=true", Integer.class, 16L)).thenReturn(0);

    assertThatThrownBy(() -> applyScheme(List.of(examWeight(null, "LEGACY:16", "20")), null))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("权重配置引用的任务或考试不存在");
  }

  @Test
  void applyRejectsSourceCodeThatContradictsSourceId() {
    assertThatThrownBy(() -> applyScheme(List.of(examWeight(17L, "LEGACY:16", "20")), null))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("考试来源与考试 id 不一致");
  }

  @Test
  void applyRejectsDuplicateSourceCode() {
    when(db.queryForObject("select count(*) from legacy_exam where id=? and active=true", Integer.class, 16L)).thenReturn(1);

    assertThatThrownBy(() -> applyScheme(List.of(examWeight(null, "LEGACY:16", "20"), examWeight(null, "LEGACY:16", "30")), null))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("同一任务或考试不能重复配置权重");
  }

  @Test
  void applyKeepsChallengeTaskValidation() {
    when(db.queryForObject("select count(*) from challenge_task where id=?", Integer.class, 5L)).thenReturn(1);

    applyScheme(List.of(), List.of(new EvaluationController.SourceWeightRequest(5L, null, new BigDecimal("50"))));

    verify(db).update(startsWith("insert into score_scheme_source_weight"), eq(SCHEME), eq("TASK"), eq(5L), eq(new BigDecimal("50")));
  }

  /** applyTemplate 的最小可运行桩：模板行、版本号、方案落库后的回读都按「只勾了考试」准备。 */
  private void applyScheme(List<EvaluationController.SourceWeightRequest> exams, List<EvaluationController.SourceWeightRequest> tasks) {
    when(db.queryForMap(startsWith("select * from evaluation_template"), eq(TEMPLATE))).thenReturn(templateRow());
    when(db.queryForObject(startsWith("select coalesce(max(version),0)+1 from score_scheme"), eq(Integer.class), eq(BATCH))).thenReturn(1);
    when(db.queryForMap(startsWith("select exam_enabled,task_enabled,qualitative_enabled"), eq(SCHEME))).thenReturn(schemeFlags());
    when(db.queryForObject(startsWith("select count(*) from score_scheme_source_weight"), eq(Integer.class), eq(SCHEME))).thenReturn(1);
    controller.applyTemplate(new EvaluationController.ApplyTemplateRequest(TEMPLATE, BATCH, MONTH, null, false, null, null, null,
        exams, tasks, null, null, null, null, null, null, null));
  }

  private static Map<String, Object> templateRow() {
    Map<String, Object> row = new LinkedHashMap<>();
    row.put("id", TEMPLATE);
    row.put("period_type", "MONTH");
    row.put("dimension_version", 2);
    return row;
  }

  private static Map<String, Object> schemeFlags() {
    Map<String, Object> row = new LinkedHashMap<>();
    row.put("exam_enabled", true);
    row.put("task_enabled", false);
    row.put("qualitative_enabled", false);
    return row;
  }

  private static EvaluationController.SourceWeightRequest examWeight(Long sourceId, String sourceCode, String weight) {
    return new EvaluationController.SourceWeightRequest(sourceId, sourceCode, new BigDecimal(weight));
  }

  /** 模板请求只有「名称 + 周期类型 + 维度权重 + 四维子权重」。 */
  private static EvaluationController.TemplateRequest template() {
    BigDecimal hundred = new BigDecimal("100"), zero = BigDecimal.ZERO, ten = new BigDecimal("10");
    return new EvaluationController.TemplateRequest("模板", null,
        true, hundred, hundred,
        false, zero, hundred,
        false, zero, hundred, "AUTO_BY_DAYS",
        false, zero, hundred,
        null, null, null,
        ten, ten, "MONTH",
        ten, ten,
        false, zero, hundred,
        false, zero, hundred,
        false, zero, hundred,
        false, zero, hundred,
        false, zero, hundred, BigDecimal.ONE, List.of(), List.of());
  }
}
