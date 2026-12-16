package com.talent.platform.employee;

import com.talent.platform.common.BusinessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import java.util.*;

@Repository
public class EmployeePortraitQuery {
  private final JdbcTemplate db;
  public EmployeePortraitQuery(JdbcTemplate db){this.db=db;}

  public Map<String,Object> employee(long id){
    var rows=db.queryForList("""
      select e.id,e.employee_no,e.name,e.onboard_date,u.avatar_token,b.name batch_name,
        cls.label class_name,bu.name business_unit_name,s.name station_name,
        tm.display_name technical_mentor_name,sm.display_name skill_mentor_name
      from employee e left join sys_user u on u.id=e.user_id
      left join talent_batch b on b.id=e.batch_id
      left join dictionary_item cls on cls.id=e.class_id and cls.type_code='CLASS'
      left join business_unit bu on bu.id=e.business_unit_id
      left join service_station s on s.id=e.station_id
      left join sys_user tm on tm.id=e.mentor_user_id
      left join sys_user sm on sm.id=e.skill_mentor_user_id where e.id=?
      """,id);
    if(rows.isEmpty())throw new BusinessException(404,"员工不存在");
    return rows.get(0);
  }
  public Map<String,Object> latestLocation(long id){return first("select to_location,occurred_at,created_at from employee_location_report where employee_id=? order by occurred_at desc,id desc limit 1",id);}
  public Map<String,Object> taskMetrics(long id){return db.queryForMap("""
    select count(*) total,count(case when status='APPROVED' then 1 end) approved,
      count(case when status in ('NOT_SUBMITTED','OVERDUE') then 1 end) not_submitted,
      count(case when status='PENDING_REVIEW' then 1 end) pending_review,
      count(case when status='RETURNED' then 1 end) returned_count,
      count(case when status='OVERDUE' or (status<>'APPROVED' and coalesce(a.window_ends_at,t.deadline)<now()) then 1 end) overdue
    from task_assignment a join challenge_task t on t.id=a.task_id where a.employee_id=?
    """,id);}
  public Map<String,Object> materialMetrics(long id){return db.queryForMap("""
    select count(*) total,count(case when x.view_count>0 then 1 end) viewed from (
      select m.id,count(v.id) view_count from course_material m
      join (select distinct cs.course_id from course_enrollment ce join course_session cs on cs.id=ce.session_id where ce.employee_id=?) assigned on assigned.course_id=m.course_id
      left join course_material_view_session v on v.material_id=m.id and v.employee_id=? group by m.id
    ) x
    """,id,id);}
  public Map<String,Object> examMetrics(long id){var online=db.queryForMap("""
    select count(*) total,count(case when exists(select 1 from exam_attempt a where a.plan_id=p.id and a.employee_id=ea.employee_id and a.submitted_at is not null) then 1 end) completed,
      count(case when coalesce(ea.window_ends_at,p.ends_at)<now() and not exists(select 1 from exam_attempt a where a.plan_id=p.id and a.employee_id=ea.employee_id) then 1 end) absent
    from exam_assignment ea join exam_plan p on p.id=ea.plan_id where ea.employee_id=? and p.status='PUBLISHED'
    """,id);var historical=db.queryForMap("select count(*) total,count(case when result_status='COMPLETED' then 1 end) completed,count(case when result_status='ABSENT' then 1 end) absent from legacy_exam_result r join history_import_batch b on b.id=r.batch_id where r.employee_id=? and r.active=true and b.status='PUBLISHED'",id);return Map.of("total",number(online.get("total"))+number(historical.get("total")),"completed",number(online.get("completed"))+number(historical.get("completed")),"absent",number(online.get("absent"))+number(historical.get("absent")));}
  public List<Map<String,Object>> publishedExamTrend(long id){var rows=db.queryForList("""
    select a.id,'ONLINE' source_type,p.id plan_id,p.name,coalesce((select ea.score_month from exam_assignment ea where ea.plan_id=p.id and ea.employee_id=a.employee_id),p.score_month) score_month,a.attempt_no,a.total_score,
      coalesce((select sum(q.score) from exam_attempt_question q where q.attempt_id=a.id),
               (select sum(q.score) from exam_paper_question q where q.paper_id=p.paper_id)) max_score
    from exam_attempt a join exam_plan p on p.id=a.plan_id
    where a.employee_id=? and a.status='GRADED' and a.published=true
      and a.id=(select x.id from exam_attempt x where x.employee_id=a.employee_id and x.plan_id=a.plan_id and x.status='GRADED' and x.published=true order by x.total_score desc,x.attempt_no desc,x.id desc limit 1)
    order by p.score_month,p.id
    """,id);rows.addAll(db.queryForList("select r.id,'LEGACY' source_type,x.id plan_id,x.name,x.score_month,1 attempt_no,r.score total_score,x.max_score from legacy_exam_result r join legacy_exam x on x.id=r.exam_id join history_import_batch b on b.id=r.batch_id where r.employee_id=? and r.active=true and r.result_status='COMPLETED' and b.status='PUBLISHED' order by x.score_month,x.id",id));return rows;}
  /**
   * 指定考试计划下，本人在所属板块已发布正式成绩中的名次与参考人数。
   * 口径为“同一场考试 + 同一板块”：板块取员工当前所属 business_unit（城轨/机动车考试内容不同，不能混排），
   * 板块内按百分制折算后排序（同场满分不一致时也不串位），同分并列同名次、后续名次占位（1,2,2,4）由 RANK() 保证；
   * 板块为空的考生归入同一个“未分配板块”组内排名，不与已分配板块混合。
   * 聚合在库内完成，只返回本人那一行，不把同场其他考生成绩读进应用。
   */
  public List<Map<String,Object>> publishedExamRanking(List<Long> planIds,long employeeId){
    if(planIds==null||planIds.isEmpty())return List.of();
    String marks=String.join(",",java.util.Collections.nCopies(planIds.size(),"?"));
    var args=new ArrayList<Object>(planIds);args.add(employeeId);
    return db.queryForList("""
      select w.plan_id,w.rank_no,w.participants from (
        select t.plan_id,t.employee_id,
          rank() over (partition by t.plan_id,t.business_unit_id order by t.pct desc) rank_no,
          count(*) over (partition by t.plan_id,t.business_unit_id) participants
        from (
          select a.plan_id,a.employee_id,e.business_unit_id,
            a.total_score*100/nullif(coalesce((select sum(q.score) from exam_attempt_question q where q.attempt_id=a.id),
                                              (select sum(q.score) from exam_paper_question q where q.paper_id=p.paper_id)),0) pct
          from exam_attempt a join exam_plan p on p.id=a.plan_id join employee e on e.id=a.employee_id
          where a.plan_id in (%s) and a.status='GRADED' and a.published=true and a.total_score is not null
            and a.id=(select x.id from exam_attempt x where x.employee_id=a.employee_id and x.plan_id=a.plan_id and x.status='GRADED' and x.published=true order by x.total_score desc,x.attempt_no desc,x.id desc limit 1)
        ) t
      ) w where w.employee_id=?
      """.formatted(marks),args.toArray());
  }
  /** 指定历史考试下，本人在所属板块已发布成绩中的名次与参考人数；板块口径同上，历史成绩按员工取最好的一次折算值。 */
  public List<Map<String,Object>> legacyExamRanking(List<Long> planIds,long employeeId){
    if(planIds==null||planIds.isEmpty())return List.of();
    String marks=String.join(",",java.util.Collections.nCopies(planIds.size(),"?"));
    var args=new ArrayList<Object>(planIds);args.add(employeeId);
    return db.queryForList("""
      select w.plan_id,w.rank_no,w.participants from (
        select t.plan_id,t.employee_id,
          rank() over (partition by t.plan_id,t.business_unit_id order by t.pct desc) rank_no,
          count(*) over (partition by t.plan_id,t.business_unit_id) participants
        from (
          select raw.plan_id,raw.employee_id,raw.business_unit_id,max(raw.pct) pct from (
            select x.id plan_id,r.employee_id,e.business_unit_id,r.score*100/nullif(x.max_score,0) pct
            from legacy_exam_result r join legacy_exam x on x.id=r.exam_id join history_import_batch b on b.id=r.batch_id
            join employee e on e.id=r.employee_id
            where x.id in (%s) and r.active=true and r.result_status='COMPLETED' and b.status='PUBLISHED' and r.score is not null
          ) raw group by raw.plan_id,raw.employee_id,raw.business_unit_id
        ) t
      ) w where w.employee_id=?
      """.formatted(marks),args.toArray());
  }
  public List<Map<String,Object>> evaluationTrend(long id,String type){return db.queryForList("""
    select s.period_key,s.final_score from score_summary s where s.employee_id=? and s.summary_type=? and s.status='PUBLISHED'
      and s.version=(select max(x.version) from score_summary x where x.employee_id=s.employee_id and x.summary_type=s.summary_type and x.period_key=s.period_key and x.status='PUBLISHED')
    order by s.period_key
    """,id,type);}
  /** 近 N 次已提交的每日练习（按练习日期倒序取，调用方再翻转为时间正序）；满分取场次生成时记录的逐题得分之和。 */
  public List<Map<String,Object>> dailyPracticeTrend(long employeeId,int limit){return db.queryForList("""
    select s.id,s.practice_date,s.total_score,s.correct_count,s.question_count,
      (select sum(sq.score) from exam_daily_session_question sq where sq.session_id=s.id) max_score
    from exam_daily_session s
    where s.employee_id=? and s.status='SUBMITTED' and s.total_score is not null
    order by s.practice_date desc,s.id desc limit ?
    """,employeeId,limit);}
  private static long number(Object value){return value instanceof Number n?n.longValue():0;}
  public List<Map<String,Object>> courseParticipation(long id){return db.queryForList("""
    select case when cs.starts_at>now() then 'UPCOMING' when cs.ends_at>=now() then 'IN_PROGRESS'
      when a.id is not null then 'ATTENDED' else 'ABSENT' end state,count(*) count
    from course_enrollment ce join course_session cs on cs.id=ce.session_id
    left join attendance a on a.session_id=ce.session_id and a.employee_id=ce.employee_id
    where ce.employee_id=? group by state
    """,id);}
  public long count(String sql,Object...args){Long n=db.queryForObject(sql,Long.class,args);return n==null?0:n;}
  public List<Map<String,Object>> rows(String sql,Object...args){return db.queryForList(sql,args);}
  public Map<String,Object> first(String sql,Object...args){var rows=db.queryForList(sql,args);return rows.isEmpty()?Map.of():rows.get(0);}
}
