package com.talent.platform.evaluation;

import com.talent.platform.security.SystemActor;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.YearMonth;
import java.time.ZoneId;

@Component
public class EvaluationScheduler {
  private final EvaluationService service;
  private final EvaluationAutomationService automation;
  private final SystemActor actor;

  public EvaluationScheduler(EvaluationService service,EvaluationAutomationService automation,SystemActor actor){
    this.service=service;this.automation=automation;this.actor=actor;
  }

  /** 每月 1 日补齐上月评价草稿与评分任务，同时预生成当月评分任务；全部幂等。 */
  @Scheduled(cron="0 0 2 1 * *",zone="Asia/Shanghai")
  public void monthly(){
    actor.runAsSystem(()->{
      ZoneId zone=ZoneId.of("Asia/Shanghai");
      YearMonth previous=YearMonth.now(zone).minusMonths(1);
      long operator=com.talent.platform.security.SecurityUtils.current().id();
      service.generateMonth(previous);
      automation.ensureMonthAutomation(previous,operator);
      automation.ensureMonthAutomation(YearMonth.now(zone),operator);
      return null;
    });
  }
}
