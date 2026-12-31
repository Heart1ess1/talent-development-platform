package com.talent.platform.evaluation;

import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EvaluationAssignmentServiceTest {
  private static LocalDateTime end(YearMonth month){return month.atEndOfMonth().atTime(23,59,59);}

  private static Map<String,Object> scheme(Integer dueDay){
    Map<String,Object> value=new LinkedHashMap<>();
    value.put("due_day",dueDay);
    return value;
  }

  @Test void dueDayDrivesTheWholePeriodDeadline(){
    YearMonth may=YearMonth.of(2027,5);
    assertEquals(LocalDateTime.of(2027,5,10,23,59,59),EvaluationAssignmentService.dueOf(scheme(10),may,null));
    // 季度取季末月：2027-Q3 的 due_day=20 落在 9 月 20 日。
    YearMonth quarterEndMonth=YearMonth.of(2027,9);
    assertEquals(LocalDateTime.of(2027,9,20,23,59,59),EvaluationAssignmentService.dueOf(scheme(20),quarterEndMonth,null));
  }

  @Test void explicitDeadlineWinsOverSchemeDueDay(){
    YearMonth may=YearMonth.of(2027,5);
    LocalDateTime explicit=LocalDateTime.of(2027,5,18,12,0,0);
    assertEquals(explicit,EvaluationAssignmentService.dueOf(scheme(10),may,explicit));
    // 显式传参优先时，方案未配置 due_day 也照用显式值。
    assertEquals(explicit,EvaluationAssignmentService.dueOf(scheme(null),may,explicit));
  }

  @Test void missingDueDayFallsBackToThePeriodEnd(){
    assertEquals(end(YearMonth.of(2027,2)),EvaluationAssignmentService.dueOf(scheme(null),YearMonth.of(2027,2),null));
    assertEquals(end(YearMonth.of(2027,12)),EvaluationAssignmentService.dueOf(new LinkedHashMap<>(),YearMonth.of(2027,12),null));
    assertEquals(end(YearMonth.of(2027,4)),EvaluationAssignmentService.dueOf(null,YearMonth.of(2027,4),null));
  }

  @Test void dueDayIsClampedIntoTheMonth(){
    // 历史脏数据 31 在小月自动收敛到当月最后一天，不会抛错也不会跨月。
    assertEquals(LocalDateTime.of(2027,2,28,23,59,59),EvaluationAssignmentService.dueOf(scheme(31),YearMonth.of(2027,2),null));
    assertEquals(LocalDateTime.of(2028,2,29,23,59,59),EvaluationAssignmentService.dueOf(scheme(31),YearMonth.of(2028,2),null));
    assertEquals(LocalDateTime.of(2027,4,1,23,59,59),EvaluationAssignmentService.dueOf(scheme(0),YearMonth.of(2027,4),null));
  }

  @Test void allScopeMatchesEveryGeneratedEmployeeTask() {
    assertTrue(EvaluationAssignmentService.scopeMatches("ALL",0L,12L,23L));
    assertTrue(EvaluationAssignmentService.scopeMatches("ALL",0L,null,null));
  }

  @Test void batchScopeOnlyMatchesTheSelectedBatch() {
    assertTrue(EvaluationAssignmentService.scopeMatches("BATCH",12L,12L,23L));
    assertFalse(EvaluationAssignmentService.scopeMatches("BATCH",12L,13L,23L));
  }

  @Test void businessUnitScopeOnlyMatchesTheSelectedUnit() {
    assertTrue(EvaluationAssignmentService.scopeMatches("BUSINESS_UNIT",23L,12L,23L));
    assertFalse(EvaluationAssignmentService.scopeMatches("BUSINESS_UNIT",23L,12L,24L));
  }

  @Test void onlyUnmatchedOrInvalidAssignmentsBecomeExceptions() {
    assertEquals(EvaluationAssignmentService.UNASSIGNED,EvaluationAssignmentService.exceptionState(0,0));
    assertEquals(EvaluationAssignmentService.CONFLICT,EvaluationAssignmentService.exceptionState(2,0));
    assertEquals(EvaluationAssignmentService.ASSIGNED,EvaluationAssignmentService.exceptionState(2,1));
  }
}
