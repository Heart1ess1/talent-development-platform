package com.talent.platform.evaluation;

import com.talent.platform.security.AuditService;
import com.talent.platform.security.CurrentUser;
import com.talent.platform.security.PermissionService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.*;

class EvaluationAssignmentControllerTest {
  private EvaluationAssignmentService service;
  private EvaluationAssignmentController controller;

  @BeforeEach
  void setUp() {
    service=mock(EvaluationAssignmentService.class);
    controller=new EvaluationAssignmentController(service,mock(PermissionService.class),mock(AuditService.class));
    var user=new CurrentUser(17L,"mentor17","导师十七","MENTOR",false);
    SecurityContextHolder.getContext().setAuthentication(
      new UsernamePasswordAuthenticationToken(user,null,List.of()));
  }

  @AfterEach void clearSecurityContext(){SecurityContextHolder.clearContext();}

  /** 我的评分任务只认当前评分人，且排除已关闭（方案删除后失效）的任务。 */
  @Test void myTasksAreAlwaysScopedToTheCurrentReviewer() {
    YearMonth month=YearMonth.of(2026,8);
    when(service.list(month,"MENTOR","PENDING",17L,null,true)).thenReturn(List.of());

    assertEquals(0,controller.mine(month,null,"MONTH","PENDING","MENTOR").data().size());
    verify(service).list(month,"MENTOR","PENDING",17L,null,true);
  }

  @Test void myQuarterTasksUseTheQuarterList() {
    when(service.quarterList("2026-Q3","QUALITATIVE","PENDING",17L,null,true)).thenReturn(List.of());

    assertEquals(0,controller.mine(null,"2026-Q3","QUARTER","PENDING","QUALITATIVE").data().size());
    verify(service).quarterList("2026-Q3","QUALITATIVE","PENDING",17L,null,true);
  }

  @Test void generateDelegatesMonthAndDeadline() {
    YearMonth month=YearMonth.of(2026,8);
    LocalDateTime deadline=LocalDateTime.of(2026,8,28,18,0);
    when(service.generateScheduled(eq(month),any(),isNull(),isNull())).thenReturn(6);

    assertEquals(6,controller.generate(new EvaluationAssignmentController.GenerateRequest(month,deadline,"MANUAL",deadline.minusDays(2),null,null)).data());
    verify(service).generateScheduled(eq(month),argThat(w->w.endsAt().equals(deadline)),isNull(),isNull());
  }

  @Test void assigningMultipleReviewersPreservesTheRequestedMode() {
    var request=new EvaluationAssignmentController.AssignRequest(
      List.of(10L,11L),List.of(21L,22L),"ADD",null,"联合评分");

    controller.assign(request);

    verify(service).assign(List.of(10L,11L),List.of(21L,22L),"ADD",null,"联合评分");
  }

  @Test void savingScopeRuleDelegatesTheTaskFirstConfiguration() {
    YearMonth month=YearMonth.of(2026,8);
    var request=new EvaluationAssignmentController.ScopeRuleRequest(
      month,"MENTOR","BUSINESS_UNIT",9L,List.of(21L,22L),null,"板块联合评分");
    when(service.saveScopeRule(month,"MENTOR","BUSINESS_UNIT",9L,List.of(21L,22L),null,"板块联合评分")).thenReturn(31L);

    assertEquals(31L,controller.saveScopeRule(request).data());
    verify(service).saveScopeRule(month,"MENTOR","BUSINESS_UNIT",9L,List.of(21L,22L),null,"板块联合评分");
  }

  @Test void reviewerAssignmentCannotBypassAuditedScheduleChanges(){
    var request=new EvaluationAssignmentController.AssignRequest(List.of(10L),List.of(21L),"ADD",LocalDateTime.now().plusDays(1),null);
    org.junit.jupiter.api.Assertions.assertThrows(com.talent.platform.common.BusinessException.class,()->controller.assign(request));
    verifyNoInteractions(service);
  }
}
