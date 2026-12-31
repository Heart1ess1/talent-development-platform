package com.talent.platform.evaluation;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.talent.platform.common.BusinessException;
import com.talent.platform.security.SecurityUtils;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.YearMonth;
import java.util.*;

/**
 * 季度 ABC 绩效划分：规则与月度一致（同批次按季度综合分排名、同分同档并进入较高档），
 * 但独立建组、独立发布，不读写 monthly_performance_* 数据。
 */
@Service
@Transactional(isolation=org.springframework.transaction.annotation.Isolation.READ_COMMITTED)
public class QuarterlyPerformanceService {
  public static final List<String> GRADES=PerformanceGrading.GRADES;
  private final JdbcTemplate db;
  private final EvaluationService evaluation;
  private final ObjectMapper json;
  public QuarterlyPerformanceService(JdbcTemplate db,EvaluationService evaluation,ObjectMapper json){this.db=db;this.evaluation=evaluation;this.json=json;}
  private long number(Object x){return ((Number)x).longValue();}
  private BigDecimal decimal(Object x){return x==null?null:new BigDecimal(String.valueOf(x));}
  private boolean yes(Object x){return Boolean.TRUE.equals(x)||x instanceof Number n&&n.intValue()!=0;}
  private List<BigDecimal> ratios(Map<String,Object> g){return List.of((BigDecimal)g.get("ratio_a"),(BigDecimal)g.get("ratio_b"),(BigDecimal)g.get("ratio_c"));}
  private String quarter(Map<String,Object> g){return String.valueOf(g.get("quarter_key"));}
  private long operator(){var auth=org.springframework.security.core.context.SecurityContextHolder.getContext().getAuthentication();return auth!=null&&auth.getPrincipal() instanceof com.talent.platform.security.CurrentUser u?u.id():db.queryForObject("select min(u.id) from sys_user u join sys_user_role r on r.user_id=u.id and r.role_code='SUPER_ADMIN'",Long.class);}
  private String encode(Object x){try{return json.writeValueAsString(x);}catch(Exception ex){throw new IllegalStateException(ex);}}
  private String token(Object x){try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(encode(x).getBytes(StandardCharsets.UTF_8)));}catch(Exception ex){throw new IllegalStateException(ex);}}
  private void requireKey(String key){if(key==null||!key.matches("[0-9]{4}-Q[1-4]"))throw new BusinessException(400,"季度格式应为2026-Q1至Q4");}
  private Map<String,Object> group(long id){var rows=db.queryForList("select g.*,b.name batch_name from quarterly_performance_group g join talent_batch b on b.id=g.talent_batch_id where g.id=?",id);if(rows.isEmpty())throw new BusinessException(404,"季度绩效方案不存在");return new LinkedHashMap<>(rows.get(0));}
  private Map<String,Object> draft(long id){var g=group(id);if(!"DRAFT".equals(g.get("status")))throw new BusinessException(409,"请先重开正式季度绩效方案，或刷新页面");return g;}
  private void lockBatch(long batch){db.queryForMap("select id from talent_batch where id=? for update",batch);}
  private void lockGroup(long id){db.queryForMap("select id from quarterly_performance_group where id=? for update",id);}
  private List<Map<String,Object>> members(long id){return db.queryForList("select * from quarterly_performance_member where group_id=? order by employee_id",id);}

  public List<Map<String,Object>> list(long batch,String key){
    requireKey(key);
    return db.queryForList("select g.*,b.name batch_name from quarterly_performance_group g join talent_batch b on b.id=g.talent_batch_id where g.talent_batch_id=? and g.quarter_key=? order by g.version desc",batch,key);
  }

  /** 默认沿用该季度内最近一个月度绩效比例；没有月度配置时按 20/70/10。 */
  public Map<String,Object> defaults(long batch,String key){
    YearMonth start=EvaluationService.quarterStart(key),end=EvaluationService.quarterEnd(key);
    var rows=db.queryForList("select ratio_a,ratio_b,ratio_c from monthly_performance_group where talent_batch_id=? and period_month between ? and ? order by period_month desc,version desc limit 1",batch,start.atDay(1),end.atEndOfMonth());
    var result=new LinkedHashMap<String,Object>();
    if(rows.isEmpty()){result.put("ratio_a",new BigDecimal("20"));result.put("ratio_b",new BigDecimal("70"));result.put("ratio_c",new BigDecimal("10"));result.put("source","DEFAULT");}
    else{result.putAll(rows.get(0));result.put("source","MONTHLY");}
    return result;
  }

  public Map<String,Object> detail(long id){
    var g=group(id);g.put("members",members(id));return g;
  }

  public long save(long batch,String key,BigDecimal a,BigDecimal b,BigDecimal c){
    requireKey(key);PerformanceGrading.validate(Arrays.asList(a,b,c));lockBatch(batch);
    var drafts=db.queryForList("select id from quarterly_performance_group where talent_batch_id=? and quarter_key=? and status='DRAFT'",batch,key);
    if(!drafts.isEmpty()){
      long id=number(drafts.get(0).get("id"));
      db.update("update quarterly_performance_group set ratio_a=?,ratio_b=?,ratio_c=?,generation=generation+1 where id=?",a,b,c,id);
      return id;
    }
    if(!list(batch,key).isEmpty())throw new BusinessException(409,"该季度绩效已发布，请由管理员重开");
    db.update("insert into quarterly_performance_group(talent_batch_id,quarter_key,version,ratio_a,ratio_b,ratio_c,created_by) values(?,?,1,?,?,?,?)",batch,key,a,b,c,operator());
    long id=db.queryForObject("select last_insert_id()",Long.class);
    refreshRoster(id);
    return id;
  }

  public void refreshRoster(long id){
    var initial=draft(id);lockBatch(number(initial.get("talent_batch_id")));lockGroup(id);
    var g=draft(id);if(((Number)g.get("version")).intValue()!=1)throw new BusinessException(409,"发布后的参评名单固定，不可刷新");
    long batch=number(g.get("talent_batch_id"));
    for(var e:db.queryForList("select id,employee_no,name from employee where batch_id=? and status='ACTIVE' order by id",batch)){
      db.update("insert ignore into quarterly_performance_member(group_id,employee_id,employee_no,employee_name) values(?,?,?,?)",id,number(e.get("id")),e.get("employee_no"),e.get("name"));
    }
    db.update("update quarterly_performance_group set generation=generation+1 where id=?",id);
  }

  public void participation(long id,long employee,boolean participating,String reason){
    lockGroup(id);draft(id);
    if(!participating&&(reason==null||reason.isBlank()||reason.length()>1000))throw new BusinessException(400,"请填写不超过 1000 字的不参评原因");
    if(db.update("update quarterly_performance_member set participating=?,exclusion_reason=? where group_id=? and employee_id=?",participating,participating?null:reason.trim(),id,employee)!=1)throw new BusinessException(404,"参评名单中没有该员工");
    db.update("update quarterly_performance_group set generation=generation+1 where id=?",id);
  }

  private Map<String,Object> refreshMember(Map<String,Object> g,Map<String,Object> member){
    var row=new LinkedHashMap<>(member);long employee=number(member.get("employee_id"));String key=quarter(g);
    row.put("grade",null);row.put("rank_no",null);row.put("error",null);row.put("missing_items",null);
    if(!yes(member.get("participating"))){row.put("final_score",null);return row;}
    try{
      var summary=latestSummary(employee,key);
      if(summary.isEmpty()){
        evaluation.writeQuarter(employee,key,evaluation.quarterSchemeFor(employee,key),null);
        summary=latestSummary(employee,key);
      }else if("DRAFT".equals(String.valueOf(summary.get(0).get("status")))){
        // 已有草稿先按当前分项刷新：方案发布时就生成的草稿分数可能已经过期，预览不能只读旧值。
        evaluation.refreshQuarterDraft(number(summary.get(0).get("id")));
        summary=latestSummary(employee,key);
      }
      if(summary.isEmpty())throw new BusinessException(400,"尚未生成季度评价草稿");
      var s=summary.get(0);long summaryId=number(s.get("id"));
      row.put("summary_id",summaryId);row.put("summary_version",s.get("version"));
      row.put("missing_items",s.get("missing_items"));
      // 缺项与豁免：与逐份发布、月度绩效共用同一判定，核定过的缺项不再阻断预览。
      String waiverReason=s.get("waiver_reason")==null?null:Objects.toString(s.get("waiver_reason"));
      BigDecimal waiverScore=EvaluationWaiverRules.waiverScore(decimal(s.get("waiver_score")),decimal(s.get("revision_override_score")),s.get("status"),decimal(s.get("final_score")));
      row.put("waiver_reason",waiverReason);row.put("waiver_score",waiverScore);
      row.put("waived",EvaluationWaiverRules.waived(s.get("missing_items"),waiverReason,waiverScore));
      row.put("final_score",waiverScore!=null?waiverScore:decimal(s.get("final_score")));
      row.put("error",EvaluationWaiverRules.blocker(s.get("missing_items"),waiverReason,waiverScore));
      if(row.get("error")==null&&row.get("final_score")==null)row.put("error","缺少有效综合分");
    }catch(BusinessException ex){row.put("summary_id",null);row.put("final_score",null);row.put("error",ex.getMessage());}
    return row;
  }

  private List<Map<String,Object>> latestSummary(long employee,String key){
    return db.queryForList("select id,version,status,final_score,missing_items,waiver_reason,waiver_score,revision_override_score from score_summary where employee_id=? and summary_type='QUARTER' and period_key=? order by version desc limit 1",employee,key);
  }

  public Map<String,Object> preview(long id){
    lockGroup(id);var g=draft(id);var rows=new ArrayList<Map<String,Object>>();
    for(var m:members(id))rows.add(refreshMember(g,m));
    var included=rows.stream().filter(m->yes(m.get("participating"))).toList();
    var blockers=new ArrayList<String>();
    if(included.isEmpty())blockers.add(g.get("batch_name")+" "+quarter(g)+" 没有参评人员");
    for(var row:included)if(row.get("error")!=null)blockers.add(row.get("employee_name")+"："+row.get("error"));
    boolean complete=!included.isEmpty()&&included.stream().allMatch(m->m.get("error")==null&&m.get("final_score")!=null);
    var distribution=PerformanceGrading.allocate(complete?included.stream().map(m->new PerformanceGrading.Score(number(m.get("employee_id")),(BigDecimal)m.get("final_score"))).toList():List.of(),ratios(g));
    var byEmployee=new HashMap<Long,PerformanceGrading.Placement>();distribution.placements().forEach(p->byEmployee.put(p.employeeId(),p));
    for(var row:rows){var placement=byEmployee.get(number(row.get("employee_id")));if(placement!=null){row.put("grade",placement.grade());row.put("rank_no",placement.rank());}}
    var target=PerformanceGrading.allocate(included.stream().map(m->new PerformanceGrading.Score(number(m.get("employee_id")),BigDecimal.ZERO)).toList(),ratios(g)).targets();
    g.put("participant_count",included.size());g.put("members",rows);g.put("targets",target);
    g.put("actual",complete?distribution.actual():null);g.put("tie_expanded",complete&&!target.equals(distribution.actual()));
    rows.sort(Comparator.<Map<String,Object>,Boolean>comparing(m->!yes(m.get("participating"))).thenComparing(m->(BigDecimal)m.get("final_score"),Comparator.nullsLast(Comparator.reverseOrder())).thenComparingLong(m->number(m.get("employee_id"))));
    var result=new LinkedHashMap<String,Object>();
    result.put("groups",List.of(g));result.put("blockingMessages",blockers);result.put("canPublish",blockers.isEmpty());
    result.put("reviewToken",token(Map.of("id",id,"ratios",ratios(g),"members",rows.stream().map(m->Map.of("id",number(m.get("employee_id")),"participating",yes(m.get("participating")),"score",Objects.toString(m.get("final_score"),""))).toList())));
    return result;
  }

  @SuppressWarnings("unchecked")
  public void publish(long id,String reviewToken){
    var first=preview(id);long batch=number(((List<Map<String,Object>>)first.get("groups")).get(0).get("talent_batch_id"));
    lockBatch(batch);lockGroup(id);var fresh=preview(id);
    if(reviewToken==null||!reviewToken.equals(fresh.get("reviewToken")))throw new BusinessException(409,"比例、名单或评分来源已变化，请重新预览并核对");
    if(!Boolean.TRUE.equals(fresh.get("canPublish")))throw new BusinessException(400,"仍有缺项或无参评人员，请先处理");
    var g=((List<Map<String,Object>>)fresh.get("groups")).get(0);String key=quarter(g);
    for(var row:(List<Map<String,Object>>)g.get("members"))if(yes(row.get("participating"))){
      long employee=number(row.get("employee_id"));long summary=number(row.get("summary_id"));
      db.update("update score_summary set status='SUPERSEDED' where employee_id=? and summary_type='QUARTER' and period_key=? and status='PUBLISHED' and id<>?",employee,key,summary);
      if(db.update("update score_summary set status='PUBLISHED',final_score=coalesce(waiver_score,final_score),published_at=now() where id=? and status='DRAFT'",summary)!=1
          && db.queryForObject("select count(*) from score_summary where id=? and status='PUBLISHED'",Integer.class,summary)==0)
        throw new BusinessException(409,"季度成绩版本已变化，请重新预览");
      db.update("update quarterly_performance_member set summary_id=?,summary_version=?,final_score=?,rank_no=?,grade=? where group_id=? and employee_id=?",summary,row.get("summary_version"),row.get("final_score"),row.get("rank_no"),row.get("grade"),id,employee);
    }
    db.update("update quarterly_performance_group set status='SUPERSEDED' where talent_batch_id=? and quarter_key=? and status='PUBLISHED'",g.get("talent_batch_id"),key);
    var snapshot=new LinkedHashMap<String,Object>();snapshot.put("targets",g.get("targets"));snapshot.put("actual",g.get("actual"));snapshot.put("tie_expanded",g.get("tie_expanded"));
    if(db.update("update quarterly_performance_group set status='PUBLISHED',participant_count=?,distribution_snapshot=cast(? as json),published_at=now() where id=? and status='DRAFT'",g.get("participant_count"),encode(snapshot),id)!=1)
      throw new BusinessException(409,"季度绩效版本已变化");
  }

  public long reopen(long id,String reason){
    if(reason==null||reason.isBlank()||reason.length()>1000)throw new BusinessException(400,"请填写不超过 1000 字的重开原因");
    var old=group(id);lockBatch(number(old.get("talent_batch_id")));lockGroup(id);old=group(id);
    if(!"PUBLISHED".equals(old.get("status")))throw new BusinessException(409,"只能重开当前正式季度绩效版本");
    db.update("update quarterly_performance_group set status='DRAFT',reopen_reason=?,published_at=null,generation=generation+1 where id=?",reason.trim(),id);
    db.update("update quarterly_performance_member set grade=null,rank_no=null where group_id=?",id);
    String key=quarter(old);
    for(var member:members(id))if(yes(member.get("participating"))){
      long employee=number(member.get("employee_id"));
      var scheme=db.queryForList("select scheme_id from score_summary where employee_id=? and summary_type='QUARTER' and period_key=? and scheme_id is not null order by version desc limit 1",Long.class,employee,key);
      if(!scheme.isEmpty())try{evaluation.writeQuarter(employee,key,evaluation.schemeById(scheme.get(0)),null);}catch(BusinessException ignored){/* 缺方案时保留旧成绩，预览会提示 */}
    }
    return id;
  }

  public Long groupFor(long employee,String key){
    var rows=db.queryForList("select g.id from quarterly_performance_group g join quarterly_performance_member m on m.group_id=g.id where m.employee_id=? and g.quarter_key=? and g.status in ('DRAFT','PUBLISHED') order by g.version desc limit 1",employee,key);
    return rows.isEmpty()?null:number(rows.get(0).get("id"));
  }

  /** 单份季度评价发布后同步绩效名单；全组齐全时按既定比例生成并锁定等级。 */
  public void syncSummaryPublished(long employee,String key){
    var rows=db.queryForList("select g.id from quarterly_performance_group g join quarterly_performance_member m on m.group_id=g.id where m.employee_id=? and g.quarter_key=? and g.status='DRAFT'",employee,key);
    if(rows.isEmpty())return;
    long id=number(rows.get(0).get("id"));lockGroup(id);var g=draft(id);
    var summary=latestSummary(employee,key);if(summary.isEmpty())return;
    var s=summary.get(0);
    db.update("update quarterly_performance_member set summary_id=?,summary_version=?,final_score=? where group_id=? and employee_id=?",s.get("id"),s.get("version"),s.get("final_score"),id,employee);
    var included=members(id).stream().filter(m->yes(m.get("participating"))).toList();
    if(included.isEmpty()||included.stream().anyMatch(m->m.get("final_score")==null))return;
    var distribution=PerformanceGrading.allocate(included.stream().map(m->new PerformanceGrading.Score(number(m.get("employee_id")),(BigDecimal)m.get("final_score"))).toList(),ratios(g));
    for(var placement:distribution.placements())db.update("update quarterly_performance_member set rank_no=?,grade=? where group_id=? and employee_id=?",placement.rank(),placement.grade(),id,placement.employeeId());
    var snapshot=new LinkedHashMap<String,Object>();snapshot.put("targets",distribution.targets());snapshot.put("actual",distribution.actual());snapshot.put("tie_expanded",!distribution.targets().equals(distribution.actual()));
    db.update("update quarterly_performance_group set status='SUPERSEDED' where talent_batch_id=? and quarter_key=? and status='PUBLISHED'",g.get("talent_batch_id"),key);
    db.update("update quarterly_performance_group set status='PUBLISHED',participant_count=?,distribution_snapshot=cast(? as json),published_at=now() where id=?",included.size(),encode(snapshot),id);
  }

  /** 季度评价重开：解锁对应季度绩效，允许重新预览与发布。 */
  public void unlockForReopen(long employee,String key,String reason){
    var rows=db.queryForList("select distinct g.id from quarterly_performance_group g join quarterly_performance_member m on m.group_id=g.id where m.employee_id=? and g.quarter_key=? and g.status='PUBLISHED'",employee,key);
    if(rows.isEmpty())return;
    long id=number(rows.get(0).get("id"));lockGroup(id);
    db.update("update quarterly_performance_group set status='DRAFT',reopen_reason=?,published_at=null,generation=generation+1 where id=?",reason==null||reason.isBlank()?"季度评价已重开":reason.trim(),id);
    db.update("update quarterly_performance_member set grade=null,rank_no=null where group_id=?",id);
  }
}
