package com.talent.platform.exam;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.talent.platform.common.BusinessException;
import com.talent.platform.security.AuditService;
import com.talent.platform.security.PermissionService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ExamPlanDeletionTest {
  private JdbcTemplate db;
  private ExamController controller;

  @BeforeEach
  void setUp() {
    db = mock(JdbcTemplate.class);
    controller = new ExamController(
        db,
        mock(PermissionService.class),
        mock(AuditService.class),
        new ObjectMapper(),
        mock(ExamScoringService.class));
  }

  @Test
  void refusesDeletingExamReferencedByActiveTemplate() {
    stubPlan(17L, "测试2", "PUBLISHED");
    stubCounts(17L, 0, 0);
    when(db.queryForList(startsWith("select t.name"), eq(String.class), eq(17L)))
        .thenReturn(List.of("年度综合评价"));

    var error = catchThrowable(() -> controller.deletePlan(17L));

    assertThat(error)
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("已被评价模板「年度综合评价」引用");
    assertThat(((BusinessException) error).getCode()).isEqualTo(409);
    verify(db, never()).update(startsWith("delete from exam_plan"), eq(17L));
  }

  @Test
  void refusesDeletingExamWithAttemptRecords() {
    stubPlan(16L, "测试", "PUBLISHED");
    stubCounts(16L, 0, 2);
    when(db.queryForList(startsWith("select t.name"), eq(String.class), eq(16L))).thenReturn(List.of());
    when(db.queryForList(startsWith("select concat(coalesce(t.name"), eq(String.class), eq(16L))).thenReturn(List.of());

    assertThatThrownBy(() -> controller.deletePlan(16L))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("作答或成绩记录");
    verify(db, never()).update(startsWith("delete from exam_plan"), eq(16L));
  }

  @Test
  void refusesDeletingPublishedExamThatStillHasAssignments() {
    stubPlan(18L, "年中考试", "PUBLISHED");
    stubCounts(18L, 3, 0);
    when(db.queryForList(startsWith("select t.name"), eq(String.class), eq(18L))).thenReturn(List.of());
    when(db.queryForList(startsWith("select concat(coalesce(t.name"), eq(String.class), eq(18L))).thenReturn(List.of());

    assertThatThrownBy(() -> controller.deletePlan(18L))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("参考人员");
    verify(db, never()).update(startsWith("delete from exam_plan"), eq(18L));
  }

  @Test
  void deletesPublishedExamWithoutAttemptsAndIgnoresSoftDeletedTemplateReferences() {
    stubPlan(17L, "测试2", "PUBLISHED");
    stubCounts(17L, 0, 0);
    // 引用方模板已被软删：不作为计分口径，查询条件里必须排除 DELETED，返回空即表示不阻断删除。
    when(db.queryForList(startsWith("select t.name"), eq(String.class), eq(17L))).thenReturn(List.of());
    when(db.queryForList(startsWith("select concat(coalesce(t.name"), eq(String.class), eq(17L))).thenReturn(List.of());

    controller.deletePlan(17L);

    var referenceSql = ArgumentCaptor.forClass(String.class);
    verify(db, times(2)).queryForList(referenceSql.capture(), eq(String.class), eq(17L));
    assertThat(referenceSql.getAllValues())
        .anySatisfy(sql -> assertThat(sql).contains("t.status<>'DELETED'"))
        .anySatisfy(sql -> assertThat(sql).contains("s.status<>'DELETED'"));
    verify(db).update(startsWith("delete from evaluation_template_source_weight"), eq(17L));
    verify(db).update(startsWith("delete from score_scheme_source_weight"), eq(17L));
    verify(db).update("delete from exam_assignment where plan_id=?", 17L);
    verify(db).update("delete from submission_opportunity where resource_type='EXAM' and resource_id=?", 17L);
    verify(db).update("delete from exam_plan where id=?", 17L);
  }

  @Test
  void policyAllowsDraftWithAssignmentsButBlocksPublishedWithAttempts() {
    assertThat(ExamDeletionPolicy.blockingReason("草稿考试", "DRAFT", 5, 0, List.of(), List.of())).isNull();
    assertThat(ExamDeletionPolicy.blockingReason("已发布考试", "PUBLISHED", 0, 1, List.of(), List.of()))
        .contains("作答或成绩记录");
    assertThat(ExamDeletionPolicy.blockingReason("已发布考试", "PUBLISHED", 0, 0, List.of("模板A"), List.of()))
        .contains("评价模板「模板A」");
    assertThat(ExamDeletionPolicy.blockingReason("已发布考试", "PUBLISHED", 0, 0, List.of(), List.of("方案A")))
        .contains("评分方案「方案A」");
  }

  private void stubPlan(Long id, String name, String status) {
    when(db.queryForList(startsWith("select id,name,status from exam_plan"), eq(id)))
        .thenReturn(List.of(Map.of("id", id, "name", name, "status", status)));
  }

  private void stubCounts(Long planId, int assignments, int attempts) {
    when(db.queryForObject(startsWith("select count(*) from exam_assignment"), eq(Integer.class), eq(planId)))
        .thenReturn(assignments);
    when(db.queryForObject(startsWith("select count(*) from exam_attempt"), eq(Integer.class), eq(planId)))
        .thenReturn(attempts);
  }
}
