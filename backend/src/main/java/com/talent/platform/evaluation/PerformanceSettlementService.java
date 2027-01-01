package com.talent.platform.evaluation;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.talent.platform.common.BusinessException;
import com.talent.platform.security.AuditService;
import com.talent.platform.security.SecurityUtils;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.YearMonth;
import java.util.*;

/**
 * 绩效等级结算：结果中心发布成绩时，在同一个事务里自动建组、校验全员齐全、按比例结算 A/B/C。
 * <p>绩效组表保留，但降级为「内部结算表」：不再由人工建组，也不再是独立的发布步骤。
 * <p>只要还有参评人的本期成绩没发布，就抛业务异常让调用方整批回滚（成绩也不发），异常信息即中文清单。
 */
@Service
@Transactional(isolation=org.springframework.transaction.annotation.Isolation.READ_COMMITTED)
public class PerformanceSettlementService {
  private static final List<BigDecimal> DEFAULT_RATIOS=List.of(new BigDecimal("20"),new BigDecimal("70"),new BigDecimal("10"));
  private final JdbcTemplate db;
  private final ObjectMapper json;
  private final AuditService audit;
  public PerformanceSettlementService(JdbcTemplate db,ObjectMapper json,AuditService audit){this.db=db;this.json=json;this.audit=audit;}

  private long number(Object x){return ((Number)x).longValue();}
  private List<BigDecimal> ratios(Map<String,Object> group){
    if(group==null)return new ArrayList<>(DEFAULT_RATIOS);
    return new ArrayList<>(List.of((BigDecimal)group.get("ratio_a"),(BigDecimal)group.get("ratio_b"),(BigDecimal)group.get("ratio_c")));
  }
  private long operator(){var auth=org.springframework.security.core.context.SecurityContextHolder.getContext().getAuthentication();return auth!=null&&auth.getPrincipal() instanceof com.talent.platform.security.CurrentUser u?u.id():db.queryForObject("select min(u.id) from sys_user u join sys_user_role r on r.user_id=u.id and r.role_code='SUPER_ADMIN'",Long.class);}
  private String encode(Object x){try{return json.writeValueAsString(x);}catch(Exception ex){throw new IllegalStateException(ex);}}
  private void lockBatch(long batch){db.queryForMap("select id from talent_batch where id=? for update",batch);}
  private List<Map<String,Object>> members(long group){return db.queryForList("select * from monthly_performance_member where group_id=? and participating=true order by employee_id",group);}

  /**
   * 月度结算：确保该批次该月有结算组 → 校验全员成绩已发布 → 按组内比例写名次与等级。
   * <p>scoreOnly=true 表示本次只发成绩、等级留待后续补算，必须管理员显式选择并填写原因，全程留审计。
   */
  public Map<String,Object> settleMonth(long batch,YearMonth month,boolean scoreOnly,String scoreOnlyReason){
    lockBatch(batch);
    if(scoreOnly)return deferGrades(batch,month,scoreOnlyReason);
    var latest=db.queryForList("select * from monthly_performance_group where talent_batch_id=? and period_month=? order by version desc limit 1",batch,month.atDay(1));
    long groupId;List<BigDecimal> ratios;
    if(latest.isEmpty()){ratios=ratios(null);groupId=createGroup(batch,month,1,ratios);}
    else{
      var group=latest.get(0);ratios=ratios(group);
      groupId="DRAFT".equals(String.valueOf(group.get("status")))?number(group.get("id")):copyVersion(group,ratios);
    }
    fillRoster(groupId,batch,month);
    return settle(groupId,month,batch,ratios);
  }

  private long createGroup(long batch,YearMonth month,int version,List<BigDecimal> ratios){
    db.update("insert into monthly_performance_group(talent_batch_id,period_month,version,ratio_a,ratio_b,ratio_c,created_by) values(?,?,?,?,?,?,?)",batch,month.atDay(1),version,ratios.get(0),ratios.get(1),ratios.get(2),operator());
    return db.queryForObject("select last_insert_id()",Long.class);
  }

  /** 正式版本之后再次发布：开一个修订版本，原名单与比例原样保留，旧版本转 SUPERSEDED。 */
  private long copyVersion(Map<String,Object> old,List<BigDecimal> ratios){
    int version=((Number)old.get("version")).intValue()+1;
    db.update("insert into monthly_performance_group(talent_batch_id,period_month,version,ratio_a,ratio_b,ratio_c,reopen_reason,created_by) values(?,?,?,?,?,?,?,?)",
      old.get("talent_batch_id"),old.get("period_month"),version,ratios.get(0),ratios.get(1),ratios.get(2),"结果中心重新发布成绩后自动生成的结算版本",operator());
    long id=db.queryForObject("select last_insert_id()",Long.class);
    db.update("insert into monthly_performance_member(group_id,employee_id,employee_no,employee_name,participating,exclusion_reason) select ?,employee_id,employee_no,employee_name,participating,exclusion_reason from monthly_performance_member where group_id=?",id,old.get("id"));
    return id;
  }

  /** 参评范围＝本批次在培且本期已生成成绩的人；人工标过不参评的成员保持原样。 */
  private void fillRoster(long group,long batch,YearMonth month){
    var employees=db.queryForList("select e.id,e.employee_no,e.name,(select count(*) from score_summary s where s.employee_id=e.id and s.summary_type='MONTH' and s.period_key=?) summaries from employee e where e.batch_id=? and e.status='ACTIVE' order by e.id",month.toString(),batch);
    for(var employee:employees){
      if(((Number)employee.get("summaries")).intValue()==0)continue;
      long id=number(employee.get("id"));
      // 人-月-批次冻结：同一个人同一个月只能由第一个结算组锁定，避免跨批次重复参评。
      db.update("insert ignore into monthly_performance_scope(employee_id,period_month,talent_batch_id) values(?,?,?)",id,month.atDay(1),batch);
      Long owner=db.queryForObject("select talent_batch_id from monthly_performance_scope where employee_id=? and period_month=?",Long.class,id,month.atDay(1));
      boolean participating=owner!=null&&owner==batch;
      db.update("insert into monthly_performance_member(group_id,employee_id,employee_no,employee_name,participating,exclusion_reason) values(?,?,?,?,?,?) on duplicate key update employee_no=values(employee_no),employee_name=values(employee_name)",
        group,id,employee.get("employee_no"),employee.get("name"),participating,participating?null:"该月已参评其他批次");
    }
  }

  private Map<String,Object> settle(long group,YearMonth month,long batch,List<BigDecimal> ratios){
    var batchName=db.queryForObject("select name from talent_batch where id=?",String.class,batch);
    var rows=members(group);
    if(rows.isEmpty())throw new BusinessException(400,"本批次「"+batchName+"」"+month+" 没有参评人员，无法结算绩效等级");
    var blockers=new ArrayList<String>();
    var scores=new ArrayList<PerformanceGrading.Score>();
    var summaries=new HashMap<Long,Map<String,Object>>();
    for(var member:rows){
      long employee=number(member.get("employee_id"));
      var published=db.queryForList("select id,version,final_score from score_summary where employee_id=? and summary_type='MONTH' and period_key=? and status='PUBLISHED'",employee,month.toString());
      String who=member.get("employee_name")+"（"+member.get("employee_no")+"）";
      if(published.isEmpty()){blockers.add(who+"：本月成绩未发布");continue;}
      BigDecimal score=published.get(0).get("final_score")==null?null:new BigDecimal(String.valueOf(published.get(0).get("final_score")));
      if(score==null||score.signum()<0||score.compareTo(new BigDecimal("100"))>0){blockers.add(who+"：缺少有效综合分");continue;}
      scores.add(new PerformanceGrading.Score(employee,score));summaries.put(employee,published.get(0));
    }
    if(!blockers.isEmpty())throw new BusinessException(400,blockerMessage(batchName,month,blockers));
    var distribution=PerformanceGrading.allocate(scores,ratios);
    for(var placement:distribution.placements()){
      var summary=summaries.get(placement.employeeId());
      db.update("update monthly_performance_member set summary_id=?,summary_version=?,final_score=?,rank_no=?,grade=? where group_id=? and employee_id=?",
        summary.get("id"),summary.get("version"),placement.score(),placement.rank(),placement.grade(),group,placement.employeeId());
    }
    db.update("update monthly_performance_group set status='SUPERSEDED' where talent_batch_id=? and period_month=? and status='PUBLISHED' and id<>?",batch,month.atDay(1),group);
    var snapshot=new LinkedHashMap<String,Object>();
    snapshot.put("targets",distribution.targets());snapshot.put("actual",distribution.actual());snapshot.put("tie_expanded",!distribution.targets().equals(distribution.actual()));
    if(db.update("update monthly_performance_group set status='PUBLISHED',participant_count=?,distribution_snapshot=cast(? as json),published_at=now() where id=? and status='DRAFT'",scores.size(),encode(snapshot),group)!=1)
      throw new BusinessException(409,"绩效结算版本已变化，请重新发布");
    var result=new LinkedHashMap<String,Object>();
    result.put("groupId",group);result.put("period",month.toString());result.put("participantCount",scores.size());
    result.put("targets",distribution.targets());result.put("actual",distribution.actual());result.put("tieExpanded",!distribution.targets().equals(distribution.actual()));
    audit.log("SETTLE_PERFORMANCE_GRADE","MONTHLY_PERFORMANCE_GROUP",group,Map.of("status","DRAFT"),result);
    return result;
  }

  private Map<String,Object> deferGrades(long batch,YearMonth month,String reason){
    var user=SecurityUtils.current();
    if(!"ADMIN".equals(user.role())&&!"SUPER_ADMIN".equals(user.role()))throw new BusinessException(403,"仅管理员可选择本次只发布成绩");
    if(reason==null||reason.isBlank())throw new BusinessException(400,"本次只发布成绩时必须填写原因");
    if(reason.trim().length()>1000)throw new BusinessException(400,"原因不能超过 1000 字");
    var result=new LinkedHashMap<String,Object>();
    result.put("scoreOnly",true);result.put("period",month.toString());result.put("batchId",batch);result.put("reason",reason.trim());
    audit.log("PUBLISH_SCORE_WITHOUT_GRADE","TALENT_BATCH",batch,Map.of("period",month.toString()),Map.of("reason",result.get("reason")));
    return result;
  }

  private String blockerMessage(String batchName,YearMonth month,List<String> blockers){
    var message=new StringBuilder("本批次「"+batchName+"」"+month+" 绩效等级无法结算，本次整批未发布：");
    for(int index=0;index<blockers.size();index++)message.append("\n").append(index+1).append(". ").append(blockers.get(index));
    return message.toString();
  }
}
