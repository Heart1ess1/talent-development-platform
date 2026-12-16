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

  @Test void examRankHandlesTiesAndSingleParticipant(){
    var scores=List.of(new BigDecimal("90"),new BigDecimal("80"),new BigDecimal("80"),new BigDecimal("70"));
    var first=EmployeePortraitService.examRank(scores,new BigDecimal("90"));
    assertThat(first.rank()).isEqualTo(1);assertThat(first.participants()).isEqualTo(4);
    var tied=EmployeePortraitService.examRank(scores,new BigDecimal("80"));
    assertThat(tied.rank()).isEqualTo(2);assertThat(tied.participants()).isEqualTo(4);
    var afterTie=EmployeePortraitService.examRank(scores,new BigDecimal("70"));
    assertThat(afterTie.rank()).isEqualTo(4);assertThat(afterTie.participants()).isEqualTo(4);
    var single=EmployeePortraitService.examRank(List.of(new BigDecimal("95")),new BigDecimal("95"));
    assertThat(single.rank()).isEqualTo(1);assertThat(single.participants()).isEqualTo(1);
    assertThat(EmployeePortraitService.examRank(List.of(),new BigDecimal("95"))).isNull();
    assertThat(EmployeePortraitService.examRank(scores,null)).isNull();
    assertThat(EmployeePortraitService.examRank(scores,new BigDecimal("60"))).isNull();
  }

  @Test void overviewExamTrendCarriesRankAndParticipants(){
    var q=mock(EmployeePortraitQuery.class);var service=new EmployeePortraitService(q);
    when(q.employee(4L)).thenReturn(new HashMap<>(Map.of("id",4L,"employee_no","004","name","赵六")));
    when(q.latestLocation(4L)).thenReturn(Map.of());
    when(q.taskMetrics(4L)).thenReturn(Map.of("total",0L,"approved",0L,"not_submitted",0L,"pending_review",0L,"returned_count",0L,"overdue",0L));
    when(q.materialMetrics(4L)).thenReturn(Map.of("total",0L,"viewed",0L));
    when(q.examMetrics(4L)).thenReturn(Map.of("total",1L,"completed",1L,"absent",0L));
    when(q.publishedExamTrend(4L)).thenReturn(List.of(Map.of("plan_id",2L,"source_type","ONLINE","name","考试","attempt_no",1,"total_score",new BigDecimal("80"),"max_score",new BigDecimal("100"),"score_month","2026-01")));
    when(q.publishedExamScores(List.of(2L))).thenReturn(List.of(
      Map.of("plan_id",2L,"employee_id",4L,"score",new BigDecimal("80")),
      Map.of("plan_id",2L,"employee_id",5L,"score",new BigDecimal("90")),
      Map.of("plan_id",2L,"employee_id",6L,"score",new BigDecimal("80"))));
    when(q.evaluationTrend(4L,"MONTH")).thenReturn(List.of());when(q.evaluationTrend(4L,"QUARTER")).thenReturn(List.of());when(q.courseParticipation(4L)).thenReturn(List.of());
    var item=service.overview(4L).examTrend().get(0);
    assertThat(item.label()).isEqualTo("考试");assertThat(item.value()).isEqualByComparingTo("80");
    assertThat(item.rank()).isEqualTo(2);assertThat(item.participants()).isEqualTo(3);
  }

  @Test void practiceTrendIsAscendingWithCorrectCountOnly(){
    var q=mock(EmployeePortraitQuery.class);var service=new EmployeePortraitService(q);
    when(q.employee(5L)).thenReturn(new HashMap<>(Map.of("id",5L,"employee_no","005","name","钱七")));
    when(q.latestLocation(5L)).thenReturn(Map.of());
    when(q.taskMetrics(5L)).thenReturn(Map.of("total",0L,"approved",0L,"not_submitted",0L,"pending_review",0L,"returned_count",0L,"overdue",0L));
    when(q.materialMetrics(5L)).thenReturn(Map.of("total",0L,"viewed",0L));
    when(q.examMetrics(5L)).thenReturn(Map.of("total",0L,"completed",0L,"absent",0L));
    when(q.publishedExamTrend(5L)).thenReturn(List.of());
    Map<String,Object> noCorrect=new HashMap<>();
    noCorrect.put("id",1L);noCorrect.put("practice_date",Date.valueOf("2026-12-03"));noCorrect.put("total_score",new BigDecimal("60"));
    noCorrect.put("correct_count",null);noCorrect.put("question_count",20L);noCorrect.put("score_per_question",new BigDecimal("5.00"));
    when(q.dailyPracticeTrend(5L,10)).thenReturn(List.of(
      Map.of("id",3L,"practice_date",Date.valueOf("2026-12-06"),"total_score",new BigDecimal("90"),"correct_count",18L,"question_count",20L,"score_per_question",new BigDecimal("5.00")),
      Map.of("id",2L,"practice_date",Date.valueOf("2026-12-05"),"total_score",new BigDecimal("75"),"correct_count",15L,"question_count",20L,"score_per_question",new BigDecimal("5.00")),
      noCorrect));
    when(q.evaluationTrend(5L,"MONTH")).thenReturn(List.of());when(q.evaluationTrend(5L,"QUARTER")).thenReturn(List.of());when(q.courseParticipation(5L)).thenReturn(List.of());
    var trend=service.overview(5L).practiceTrend();
    assertThat(trend).extracting(EmployeePortraitDtos.ChartItem::label).containsExactly("12-03","12-05","12-06");
    assertThat(trend.get(2).meta()).isEqualTo("正确 18/20");
    assertThat(trend.get(1).meta()).isEqualTo("正确 15/20");
    assertThat(trend.get(0).meta()).isNull();
    assertThat(trend).allSatisfy(item->{if(item.meta()!=null){assertThat(item.meta()).doesNotContain("分");assertThat(item.meta()).doesNotContain("秒");}});
    assertThat(trend.get(2).maxValue()).isEqualByComparingTo("100");
  }

  private void authenticate(String role,String scope){SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(new CurrentUser(7L,"u","U",role,false,1,Set.of(),scope),null,List.of()));}
}
