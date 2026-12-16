package com.talent.platform.employee;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import com.talent.platform.security.CurrentUser;
import java.math.BigDecimal;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class EmployeePortraitServiceTest {
  @AfterEach void clear(){SecurityContextHolder.clearContext();}
  @Test void overviewKeepsUnassignedAndRealZeroDistinct(){
    var q=mock(EmployeePortraitQuery.class);var service=new EmployeePortraitService(q);
    when(q.employee(1L)).thenReturn(new HashMap<>(Map.of("id",1L,"employee_no","001","name","张三","onboard_date",Date.valueOf(LocalDate.of(2026,1,1)))));
    when(q.latestLocation(1L)).thenReturn(Map.of());
    when(q.taskMetrics(1L)).thenReturn(Map.of("total",0L,"approved",0L,"not_submitted",0L,"pending_review",0L,"returned_count",0L,"overdue",0L));
    when(q.materialMetrics(1L)).thenReturn(Map.of("total",0L,"viewed",0L));
    when(q.examMetrics(1L)).thenReturn(Map.of("total",1L,"completed",1L,"absent",0L));
    when(q.publishedExamTrend(1L)).thenReturn(List.of(Map.of("plan_id",2L,"name","考试","attempt_no",1,"total_score",BigDecimal.ZERO,"max_score",new BigDecimal("100"),"score_month",Date.valueOf("2026-01-01"))));
    when(q.evaluationTrend(1L,"MONTH")).thenReturn(List.of());when(q.evaluationTrend(1L,"QUARTER")).thenReturn(List.of());when(q.courseParticipation(1L)).thenReturn(List.of());
    var result=service.overview(1L);var task=result.metrics().stream().filter(x->x.key().equals("taskCompletion")).findFirst().orElseThrow();var exam=result.metrics().stream().filter(x->x.key().equals("examAverage")).findFirst().orElseThrow();
    assertThat(task.state()).isEqualTo("UNASSIGNED");assertThat(task.value()).isNull();assertThat(exam.value()).isEqualByComparingTo(BigDecimal.ZERO);assertThat(exam.state()).isEqualTo("VALUE");
  }

  @Test void overdueTaskRemainsInMutuallyExclusivePendingBucket(){
    var q=mock(EmployeePortraitQuery.class);var service=new EmployeePortraitService(q);
    when(q.employee(2L)).thenReturn(new HashMap<>(Map.of("id",2L,"employee_no","002","name","李四")));
    when(q.latestLocation(2L)).thenReturn(Map.of());
    when(q.taskMetrics(2L)).thenReturn(Map.of("total",1L,"approved",0L,"not_submitted",1L,"pending_review",0L,"returned_count",0L,"overdue",1L));
    when(q.materialMetrics(2L)).thenReturn(Map.of("total",0L,"viewed",0L));
    when(q.examMetrics(2L)).thenReturn(Map.of("total",0L,"completed",0L,"absent",0L));
    when(q.publishedExamTrend(2L)).thenReturn(List.of());when(q.evaluationTrend(2L,"MONTH")).thenReturn(List.of());when(q.evaluationTrend(2L,"QUARTER")).thenReturn(List.of());when(q.courseParticipation(2L)).thenReturn(List.of());
    var taskStatus=service.overview(2L).taskStatus();
    assertThat(taskStatus).filteredOn(x->x.key().equals("NOT_SUBMITTED")).singleElement().extracting(EmployeePortraitDtos.ChartItem::value).isEqualTo(BigDecimal.ONE);
    assertThat(taskStatus).filteredOn(x->x.key().equals("OVERDUE")).singleElement().extracting(EmployeePortraitDtos.ChartItem::value).isEqualTo(BigDecimal.ONE);
    assertThat(taskStatus.stream().limit(4).map(EmployeePortraitDtos.ChartItem::value).reduce(BigDecimal.ZERO,BigDecimal::add)).isEqualByComparingTo(BigDecimal.ONE);
  }

  @Test void stationReviewCommentVisibleToEmployeeAndManager(){
    var q=mock(EmployeePortraitQuery.class);
    when(q.employee(3L)).thenReturn(new HashMap<>(Map.of("id",3L,"employee_no","003","name","王五")));
    Map<String,Object> historyRow=new HashMap<>();
    historyRow.put("id",8L);historyRow.put("current_station_name","一站");historyRow.put("requested_station_name","二站");
    historyRow.put("reviewed_at",Timestamp.valueOf(LocalDateTime.of(2026,3,1,9,0)));historyRow.put("review_comment","内部审批意见");
    when(q.rows(anyString(),any())).thenReturn(List.of(historyRow));
    var service=new EmployeePortraitService(q);
    authenticate("EMPLOYEE","SELF");
    assertThat(service.stations(3L).history()).singleElement().extracting(EmployeePortraitDtos.StationHistory::comment).isEqualTo("内部审批意见");
    authenticate("STATION_MANAGER","STATION");
    assertThat(service.stations(3L).history()).singleElement().extracting(EmployeePortraitDtos.StationHistory::comment).isEqualTo("内部审批意见");
  }

  @Test void overviewExamTrendCarriesRankAndParticipants(){
    var q=mock(EmployeePortraitQuery.class);var service=new EmployeePortraitService(q);
    stubOverview(q,4L,List.of(Map.of("plan_id",2L,"source_type","ONLINE","name","考试","attempt_no",1,"total_score",new BigDecimal("80"),"max_score",new BigDecimal("100"),"score_month","2026-01")));
    when(q.publishedExamRanking(List.of(2L),4L)).thenReturn(List.of(Map.of("plan_id",2L,"rank_no",2,"participants",3)));
    var item=service.overview(4L).examTrend().get(0);
    assertThat(item.key()).isEqualTo("ONLINE:2");assertThat(item.label()).isEqualTo("考试");assertThat(item.value()).isEqualByComparingTo("80");
    assertThat(item.rank()).isEqualTo(2);assertThat(item.participants()).isEqualTo(3);
  }

  @Test void examTrendSeparatesOnlinePlanAndLegacyExamWithSameId(){
    var q=mock(EmployeePortraitQuery.class);var service=new EmployeePortraitService(q);
    stubOverview(q,6L,List.of(
      Map.of("plan_id",5L,"source_type","ONLINE","name","在线考试","attempt_no",1,"total_score",new BigDecimal("80"),"max_score",new BigDecimal("100"),"score_month","2026-02"),
      Map.of("plan_id",5L,"source_type","LEGACY","name","历史考试","attempt_no",1,"total_score",new BigDecimal("60"),"max_score",new BigDecimal("100"),"score_month","2025-12")));
    when(q.publishedExamRanking(List.of(5L),6L)).thenReturn(List.of(Map.of("plan_id",5L,"rank_no",2,"participants",4)));
    when(q.legacyExamRanking(List.of(5L),6L)).thenReturn(List.of(Map.of("plan_id",5L,"rank_no",1,"participants",2)));
    var trend=service.overview(6L).examTrend();
    assertThat(trend).extracting(EmployeePortraitDtos.ExamTrendItem::key).containsExactly("ONLINE:5","LEGACY:5");
    assertThat(trend.get(0).rank()).isEqualTo(2);assertThat(trend.get(0).participants()).isEqualTo(4);
    assertThat(trend.get(1).rank()).isEqualTo(1);assertThat(trend.get(1).participants()).isEqualTo(2);
  }

  @Test void examTrendLeavesRankEmptyWhenEmployeeHasNoPublishedRank(){
    var q=mock(EmployeePortraitQuery.class);var service=new EmployeePortraitService(q);
    stubOverview(q,7L,List.of(Map.of("plan_id",8L,"source_type","ONLINE","name","考试","attempt_no",1,"total_score",new BigDecimal("70"),"max_score",new BigDecimal("100"),"score_month","2026-03")));
    var item=service.overview(7L).examTrend().get(0);
    assertThat(item.rank()).isNull();assertThat(item.participants()).isNull();
  }

  @Test void practiceTrendIsAscendingWithSessionFullScore(){
    var q=mock(EmployeePortraitQuery.class);var service=new EmployeePortraitService(q);
    stubOverview(q,5L,List.of());
    Map<String,Object> partial=new HashMap<>();
    partial.put("id",1L);partial.put("practice_date",Date.valueOf("2026-12-03"));partial.put("total_score",new BigDecimal("20"));
    partial.put("correct_count",null);partial.put("question_count",5L);partial.put("max_score",new BigDecimal("25"));
    when(q.dailyPracticeTrend(5L,10)).thenReturn(List.of(
      Map.of("id",3L,"practice_date",Date.valueOf("2026-12-06"),"total_score",new BigDecimal("90"),"correct_count",18L,"question_count",20L,"max_score",new BigDecimal("100.00")),
      Map.of("id",2L,"practice_date",Date.valueOf("2026-12-05"),"total_score",new BigDecimal("75"),"correct_count",15L,"question_count",20L,"max_score",new BigDecimal("100.00")),
      partial));
    var trend=service.overview(5L).practiceTrend();
    assertThat(trend).extracting(EmployeePortraitDtos.ChartItem::label).containsExactly("12-03","12-05","12-06");
    assertThat(trend.get(2).meta()).isEqualTo("正确 18/20");
    assertThat(trend.get(1).meta()).isEqualTo("正确 15/20");
    assertThat(trend.get(0).meta()).isNull();
    assertThat(trend).allSatisfy(item->{if(item.meta()!=null){assertThat(item.meta()).doesNotContain("分");assertThat(item.meta()).doesNotContain("秒");}});
    assertThat(trend.get(2).maxValue()).isEqualByComparingTo("100");
    // 满分跟随场次快照：5 题 × 5 分 = 25，而不是按计划当前每题分值推算
    assertThat(trend.get(0).maxValue()).isEqualByComparingTo("25");
  }

  /** 概览其余查询统一桩，用例只关注考试趋势与练习趋势。 */
  private void stubOverview(EmployeePortraitQuery q,long id,List<Map<String,Object>> examTrend){
    when(q.employee(id)).thenReturn(new HashMap<>(Map.of("id",id,"employee_no","00"+id,"name","员工"+id)));
    when(q.latestLocation(id)).thenReturn(Map.of());
    when(q.taskMetrics(id)).thenReturn(Map.of("total",0L,"approved",0L,"not_submitted",0L,"pending_review",0L,"returned_count",0L,"overdue",0L));
    when(q.materialMetrics(id)).thenReturn(Map.of("total",0L,"viewed",0L));
    when(q.examMetrics(id)).thenReturn(Map.of("total",0L,"completed",0L,"absent",0L));
    when(q.publishedExamTrend(id)).thenReturn(examTrend);
    when(q.evaluationTrend(id,"MONTH")).thenReturn(List.of());when(q.evaluationTrend(id,"QUARTER")).thenReturn(List.of());when(q.courseParticipation(id)).thenReturn(List.of());
  }

  private void authenticate(String role,String scope){SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(new CurrentUser(7L,"u","U",role,false,1,Set.of(),scope),null,List.of()));}
}
