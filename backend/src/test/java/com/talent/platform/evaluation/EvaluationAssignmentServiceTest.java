package com.talent.platform.evaluation;

import com.talent.platform.common.BusinessException;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

class EvaluationAssignmentServiceTest {
  private static LocalDateTime end(YearMonth month){return month.atEndOfMonth().atTime(23,59,59);}

  private static Map<String,Object> scheme(LocalDateTime dueAt){
    Map<String,Object> value=new LinkedHashMap<>();
    value.put("due_at",dueAt);
    return value;
  }

  @Test void schemeDueAtDrivesTheWholePeriodDeadline(){
    YearMonth may=YearMonth.of(2027,5);
    assertEquals(LocalDateTime.of(2027,5,10,18,30,0),EvaluationAssignmentService.dueOf(scheme(LocalDateTime.of(2027,5,10,18,30,0)),may,null));
    // 季度截止时刻就是方案上的具体时间，不再按季末月的第 N 日推导。
    YearMonth quarterEndMonth=YearMonth.of(2027,9);
    assertEquals(LocalDateTime.of(2027,9,20,9,0,0),EvaluationAssignmentService.dueOf(scheme(LocalDateTime.of(2027,9,20,9,0,0)),quarterEndMonth,null));
  }

  @Test void explicitDeadlineWinsOverSchemeDueAt(){
    YearMonth may=YearMonth.of(2027,5);
    LocalDateTime explicit=LocalDateTime.of(2027,5,18,12,0,0);
    assertEquals(explicit,EvaluationAssignmentService.dueOf(scheme(LocalDateTime.of(2027,5,10,18,30,0)),may,explicit));
    // 显式传参优先时，方案未配置 due_at 也照用显式值。
    assertEquals(explicit,EvaluationAssignmentService.dueOf(scheme(null),may,explicit));
  }

  @Test void missingDueAtFallsBackToThePeriodEnd(){
    assertEquals(end(YearMonth.of(2027,2)),EvaluationAssignmentService.dueOf(scheme(null),YearMonth.of(2027,2),null));
    assertEquals(end(YearMonth.of(2027,12)),EvaluationAssignmentService.dueOf(new LinkedHashMap<>(),YearMonth.of(2027,12),null));
    assertEquals(end(YearMonth.of(2027,4)),EvaluationAssignmentService.dueOf(null,YearMonth.of(2027,4),null));
  }

  @Test void schemeDueAtAcceptsTimestampAndTextFromDatabase(){
    // 方案行既可能以 Timestamp 返回，也可能被转成文本（如快照/缓存），两种都要还原到同一时刻。
    YearMonth may=YearMonth.of(2027,5);
    LocalDateTime value=LocalDateTime.of(2027,5,20,9,15,30);
    Map<String,Object> timestamp=new LinkedHashMap<>();
    timestamp.put("due_at",java.sql.Timestamp.valueOf(value));
    assertEquals(value,EvaluationAssignmentService.dueOf(timestamp,may,null));
    Map<String,Object> text=new LinkedHashMap<>();
    text.put("due_at","2027-05-20 09:15:30.0");
    assertEquals(value,EvaluationAssignmentService.dueOf(text,may,null));
  }

  @Test void expiredSchemeDueAtFallsBackForAutomaticGenerationOnly(){
    YearMonth past=YearMonth.of(2020,5);
    Map<String,Object> scheme=scheme(LocalDateTime.of(2020,5,10,18,30,0));
    // 自动生成：回落到周期末，并把告警明细交给回调（由服务写操作日志）。
    List<Map<String,Object>> alerts=new ArrayList<>();
    assertEquals(end(past),EvaluationAssignmentService.dueOf(scheme,past,null,true,alerts::add));
    assertEquals(1,alerts.size());
    assertEquals("2020-05-10 18:30:00",alerts.get(0).get("expiredDueAt"));
    assertEquals("2020-05-31 23:59:59",alerts.get(0).get("fallbackDueAt"));
    assertTrue(String.valueOf(alerts.get(0).get("message")).contains("请尽快重设整场截止时间"));
    // 手动生成：直接报错，既不回落也不写告警。
    assertThrows(BusinessException.class,()->EvaluationAssignmentService.dueOf(scheme,past,null));
    assertThrows(BusinessException.class,()->EvaluationAssignmentService.dueOf(scheme,past,null,false,detail->fail("手动生成不应触发自动兜底告警")));
    // 显式传参是操作人明确指定的时刻，不参与过期判定。
    LocalDateTime explicit=LocalDateTime.of(2020,5,20,9,0,0);
    assertEquals(explicit,EvaluationAssignmentService.dueOf(scheme,past,explicit));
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
