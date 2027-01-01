package com.talent.platform.evaluation;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.talent.platform.common.BusinessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.format.DateTimeParseException;
import java.util.*;

/** 加分 / 减分任务化：申报、评定、直接登记与撤销，最终统一写 score_adjustment。 */
@Service
public class AdjustmentService {
  private final JdbcTemplate db;
  private final EvaluationService evaluation;
  private final EvaluationRevisionService revisions;
  private final ObjectMapper json;
  public AdjustmentService(JdbcTemplate db,EvaluationService evaluation,EvaluationRevisionService revisions,ObjectMapper json){this.db=db;this.evaluation=evaluation;this.revisions=revisions;this.json=json;}

  private long number(Object value){return ((Number)value).longValue();}
  private String text(Object value){return value==null?null:String.valueOf(value);}

  public record ClaimSubmission(Long employeeId,Long categoryId,String content,Long evidenceFileId){}

  /** 参与范围：全部员工（所属批次）、按批次/板块/班级筛选、手动挑选，多种方式取并集。 */
  public record Scope(boolean all,List<Long> batchIds,List<Long> businessUnitIds,List<Long> classIds,List<Long> employeeIds){
    public static Scope manual(List<Long> employeeIds){return new Scope(false,List.of(),List.of(),List.of(),employeeIds);}
  }

  public Map<String,Object> task(long id,boolean lock){
    var rows=db.queryForList("select t.*,b.name batch_name,u.display_name creator_name from adjustment_task t join talent_batch b on b.id=t.talent_batch_id join sys_user u on u.id=t.created_by where t.id=?"+(lock?" for update":""),id);
    if(rows.isEmpty())throw new BusinessException(404,"加减分任务不存在");
    var task=new LinkedHashMap<>(rows.get(0));
    task.put("scope",parseScope(task.get("scope_snapshot")));
    task.put("categories",db.queryForList("select c.* from adjustment_task_category tc join evaluation_adjustment_category c on c.id=tc.category_id where tc.task_id=? order by c.sort_order,c.id",id));
    task.put("participants",db.queryForList("select * from adjustment_task_participant where task_id=? order by employee_no_snapshot",id));
    task.put("participantCount",db.queryForObject("select count(*) from adjustment_task_participant where task_id=?",Integer.class,id));
    task.put("claimCount",db.queryForObject("select count(*) from adjustment_claim where task_id=?",Integer.class,id));
    task.put("pendingCount",db.queryForObject("select count(*) from adjustment_claim where task_id=? and status='SUBMITTED'",Integer.class,id));
    task.put("approvedCount",db.queryForObject("select count(*) from adjustment_claim where task_id=? and status='APPROVED'",Integer.class,id));
    task.put("scoredPoints",db.queryForObject("select coalesce(sum(awarded_points),0) from adjustment_claim where task_id=? and status='APPROVED'",BigDecimal.class,id));
    return task;
  }

  public List<Map<String,Object>> tasks(String periodType,String periodKey,String status,Long batchId){
    var args=new ArrayList<Object>();
    // claim_count / pending_count 是「申报项数」，claim_employee_count / pending_employee_count 是「人数」口径：
    // 有申报的员工数、仍有未评申报的员工数（只要有一条没评完就算待评）。
    String sql="select t.*,b.name batch_name,(select count(*) from adjustment_task_participant p where p.task_id=t.id) participant_count,(select count(*) from adjustment_claim c where c.task_id=t.id) claim_count,(select count(*) from adjustment_claim c where c.task_id=t.id and c.status='SUBMITTED') pending_count,(select count(*) from adjustment_claim c where c.task_id=t.id and c.status='APPROVED') approved_count,(select count(distinct c.employee_id) from adjustment_claim c where c.task_id=t.id) claim_employee_count,(select count(distinct c.employee_id) from adjustment_claim c where c.task_id=t.id and c.status='SUBMITTED') pending_employee_count from adjustment_task t join talent_batch b on b.id=t.talent_batch_id where 1=1";
    if(periodType!=null&&!periodType.isBlank()){sql+=" and t.period_type=?";args.add(periodType);}
    if(periodKey!=null&&!periodKey.isBlank()){sql+=" and t.period_key=?";args.add(periodKey);}
    if(status!=null&&!status.isBlank()){sql+=" and t.status=?";args.add(status);}
    if(batchId!=null){sql+=" and t.talent_batch_id=?";args.add(batchId);}
    return db.queryForList(sql+" order by t.period_key desc,t.id desc",args.toArray());
  }

  public static String normalizePeriodKey(String periodType,String key){
    if("QUARTER".equals(periodType)){
      EvaluationService.quarterStart(key);
      return key;
    }
    if(key==null||!key.matches("[0-9]{4}-[0-9]{2}"))throw new BusinessException(400,"月度格式应为2026-04");
    return key;
  }

  public static LocalDate settleMonth(String periodType,String periodKey){
    return "QUARTER".equals(periodType)?EvaluationService.quarterEnd(periodKey).atDay(1):YearMonth.parse(periodKey).atDay(1);
  }

  @Transactional
  public Long create(String title,String adjustType,String periodType,String periodKey,Long batchId,LocalDateTime deadline,Integer maxClaims,String note,List<Long> categoryIds,Scope scope,Long operator){
    String type=normalizePeriodKey(periodType,periodKey);String normalizedPeriodType="QUARTER".equals(periodType)?"QUARTER":"MONTH";
    validateCategories(adjustType,categoryIds);
    if(scope==null)scope=Scope.manual(List.of());
    List<Long> participants=resolveScope(batchId,scope,true);
    db.update("insert into adjustment_task(title,adjust_type,period_type,period_key,talent_batch_id,scope_mode,scope_snapshot,deadline,max_claims_per_employee,note,created_by) values(?,?,?,?,?,?,cast(? as json),?,?,?,?)",
      title.trim(),adjustType,normalizedPeriodType,type,batchId,scopeMode(scope),encode(scopeJson(scope,participants.size())),deadline,maxClaims==null||maxClaims<1?3:maxClaims,note,operator);
    Long id=db.queryForObject("select last_insert_id()",Long.class);
    saveCategories(id,categoryIds);saveParticipants(id,participants);
    return id;
  }

  @Transactional
  public void update(Long id,String title,String adjustType,String periodType,String periodKey,Long batchId,LocalDateTime deadline,Integer maxClaims,String note,List<Long> categoryIds,Scope scope,Integer version,Long operator){
    var task=task(id,true);
    if(!"DRAFT".equals(task.get("status")))throw new BusinessException(409,"只有草稿任务可以编辑");
    checkVersion(task,version);
    String type=normalizePeriodKey(periodType,periodKey);String normalizedPeriodType="QUARTER".equals(periodType)?"QUARTER":"MONTH";
    validateCategories(adjustType,categoryIds);
    if(scope==null)scope=Scope.manual(List.of());
    List<Long> participants=resolveScope(batchId,scope,true);
    db.update("update adjustment_task set title=?,adjust_type=?,period_type=?,period_key=?,talent_batch_id=?,scope_mode=?,scope_snapshot=cast(? as json),deadline=?,max_claims_per_employee=?,note=?,version=version+1 where id=?",
      title.trim(),adjustType,normalizedPeriodType,type,batchId,scopeMode(scope),encode(scopeJson(scope,participants.size())),deadline,maxClaims==null||maxClaims<1?3:maxClaims,note,id);
    db.update("delete from adjustment_task_category where task_id=?",id);saveCategories(id,categoryIds);
    db.update("delete from adjustment_task_participant where task_id=?",id);saveParticipants(id,participants);
  }

  private void checkVersion(Map<String,Object> task,Integer version){if(version!=null&&((Number)task.get("version")).intValue()!=version)throw new BusinessException(409,"任务已更新，请刷新");}

  private void validateCategories(String adjustType,List<Long> categoryIds){
    if(categoryIds==null||categoryIds.isEmpty())throw new BusinessException(400,"请选择至少一个加减分类别");
    for(Long categoryId:categoryIds){
      var rows=db.queryForList("select adjust_type,enabled from evaluation_adjustment_category where id=?",categoryId);
      if(rows.isEmpty())throw new BusinessException(400,"加减分类别不存在");
      if(!adjustType.equals(rows.get(0).get("adjust_type")))throw new BusinessException(400,"类别类型与任务类型不一致");
      if(!(Boolean.TRUE.equals(rows.get(0).get("enabled"))||rows.get(0).get("enabled") instanceof Number n&&n.intValue()!=0))throw new BusinessException(400,"类别已停用，请重新选择");
    }
  }

  private void saveCategories(Long task,List<Long> categoryIds){for(Long id:new LinkedHashSet<>(categoryIds))db.update("insert into adjustment_task_category(task_id,category_id) values(?,?)",task,id);}

  private void saveParticipants(Long task,List<Long> employeeIds){
    for(Long employee:employeeIds){
      var rows=db.queryForList("select e.employee_no,e.name,b.name batch_name,bu.name business_unit_name,c.label class_name from employee e join talent_batch b on b.id=e.batch_id left join business_unit bu on bu.id=e.business_unit_id left join dictionary_item c on c.id=e.class_id where e.id=? and e.status='ACTIVE'",employee);
      if(rows.isEmpty())throw new BusinessException(400,"参与员工不存在或已停用");
      var row=rows.get(0);
      db.update("insert into adjustment_task_participant(task_id,employee_id,employee_no_snapshot,employee_name_snapshot,batch_name_snapshot,business_unit_name_snapshot,class_name_snapshot) values(?,?,?,?,?,?,?)",
        task,employee,row.get("employee_no"),row.get("name"),row.get("batch_name"),row.get("business_unit_name"),row.get("class_name"));
    }
  }

  /** 解析参与范围，返回去重后的在职员工；strict 为真且结果为空时拒绝保存。 */
  private List<Long> resolveScope(Long owningBatch,Scope scope,boolean strict){
    Set<Long> ids=new LinkedHashSet<>();
    if(scope==null)scope=new Scope(false,List.of(),List.of(),List.of(),List.of());
    if(scope.all()){
      if(owningBatch==null)throw new BusinessException(400,"选择全部员工前请先选择培养批次");
      ids.addAll(db.queryForList("select id from employee where status='ACTIVE' and batch_id=?",Long.class,owningBatch));
    }
    if(!scope.batchIds().isEmpty()||!scope.businessUnitIds().isEmpty()||!scope.classIds().isEmpty()){
      var sql=new StringBuilder("select id from employee where status='ACTIVE'");var args=new ArrayList<Object>();
      List<Long> batchFilter=scope.batchIds().isEmpty()?(owningBatch==null?List.of():List.of(owningBatch)):scope.batchIds();
      appendIn(sql,args,"batch_id",batchFilter);appendIn(sql,args,"business_unit_id",scope.businessUnitIds());appendIn(sql,args,"class_id",scope.classIds());
      ids.addAll(db.queryForList(sql.toString(),Long.class,args.toArray()));
    }
    for(Long employee:new LinkedHashSet<>(scope.employeeIds())){
      Integer active=db.queryForObject("select count(*) from employee where id=? and status='ACTIVE'",Integer.class,employee);
      if(active==null||active==0)throw new BusinessException(400,"手动选择的员工不存在或已停用");
      ids.add(employee);
    }
    if(strict&&ids.isEmpty())throw new BusinessException(400,"参与范围没有匹配到任何在职员工，请调整范围条件");
    return new ArrayList<>(ids);
  }

  private void appendIn(StringBuilder sql,List<Object> args,String column,List<Long> values){
    if(values==null||values.isEmpty())return;
    sql.append(" and ").append(column).append(" in (").append(String.join(",",Collections.nCopies(values.size(),"?"))).append(")");
    args.addAll(values);
  }

  private String scopeMode(Scope scope){
    List<String> parts=new ArrayList<>();
    if(scope.all())parts.add("ALL");
    if(!scope.batchIds().isEmpty()||!scope.businessUnitIds().isEmpty()||!scope.classIds().isEmpty())parts.add("FILTER");
    if(!scope.employeeIds().isEmpty())parts.add("MANUAL");
    return parts.isEmpty()?"MANUAL":String.join("+",parts);
  }

  private Map<String,Object> scopeJson(Scope scope,int resolvedCount){
    Map<String,Object> value=new LinkedHashMap<>();
    value.put("all",scope.all());value.put("batchIds",scope.batchIds());value.put("businessUnitIds",scope.businessUnitIds());value.put("classIds",scope.classIds());value.put("employeeIds",scope.employeeIds());value.put("resolvedCount",resolvedCount);
    return value;
  }

  private Scope parseScope(Object snapshot){
    if(snapshot==null)return new Scope(false,List.of(),List.of(),List.of(),List.of());
    try{
      JsonNode node=json.readTree(String.valueOf(snapshot));
      return new Scope(node.path("all").asBoolean(false),longList(node.path("batchIds")),longList(node.path("businessUnitIds")),longList(node.path("classIds")),longList(node.path("employeeIds")));
    }catch(Exception error){throw new IllegalStateException("参与范围快照解析失败",error);}
  }

  private List<Long> longList(JsonNode node){var list=new ArrayList<Long>();node.forEach(item->list.add(item.asLong()));return list;}

  @Transactional
  public void publish(Long id,Integer version){
    var task=task(id,true);
    if(!"DRAFT".equals(task.get("status")))throw new BusinessException(409,"仅草稿任务可以发布");
    checkVersion(task,version);
    @SuppressWarnings("unchecked") var categories=(List<Map<String,Object>>)task.get("categories");
    if(categories.isEmpty())throw new BusinessException(400,"请先选择加减分类别");
    Scope scope=parseScope(task.get("scope_snapshot"));
    List<Long> participants=resolveScope(number(task.get("talent_batch_id")),scope,true);
    db.update("delete from adjustment_task_participant where task_id=?",id);
    saveParticipants(id,participants);
    requirePublishedScheme(task);
    db.update("update adjustment_task set scope_mode=?,scope_snapshot=cast(? as json),status='PUBLISHED',version=version+1 where id=?",scopeMode(scope),encode(scopeJson(scope,participants.size())),id);
  }

  private void requirePublishedScheme(Map<String,Object> task){
    String periodType=String.valueOf(task.get("period_type")),periodKey=String.valueOf(task.get("period_key"));
    LocalDate start="QUARTER".equals(periodType)?EvaluationService.quarterStart(periodKey).atDay(1):YearMonth.parse(periodKey).atDay(1);
    List<Long> batches=db.queryForList("select distinct e.batch_id from adjustment_task_participant p join employee e on e.id=p.employee_id where p.task_id=?",Long.class,task.get("id"));
    if(batches.isEmpty())batches=List.of(number(task.get("talent_batch_id")));
    for(Long batch:batches){
      Integer count=db.queryForObject("select count(*) from score_scheme where batch_id=? and period_type=? and status in ('PUBLISHED','RETIRED') and dimension_version>=2 and effective_month<=?",Integer.class,batch,periodType,start);
      if(count==null||count==0)throw new BusinessException(400,"参与人所在培养批次在目标周期还没有已发布的八维评分方案（旧六维方案不可再用于新任务），评定后无处计分");
    }
  }

  @Transactional
  public void close(Long id,Integer version){
    var task=task(id,true);
    if(!"PUBLISHED".equals(task.get("status")))throw new BusinessException(409,"只有已发布任务可以结束申报");
    checkVersion(task,version);
    db.update("update adjustment_task set status='CLOSED',version=version+1 where id=?",id);
  }

  @Transactional
  public void delete(Long id,Integer version){
    var task=task(id,true);
    if(!"DRAFT".equals(task.get("status")))throw new BusinessException(409,"仅草稿任务可以删除");
    checkVersion(task,version);
    db.update("delete from adjustment_task_category where task_id=?",id);
    db.update("delete from adjustment_task_participant where task_id=?",id);
    db.update("delete from adjustment_task where id=?",id);
  }

  public List<Map<String,Object>> claims(Long taskId,String status,String keyword){
    var args=new ArrayList<Object>();args.add(taskId);
    String sql="select c.*,e.employee_no,e.name employee_name,e.business_unit_id,cat.name category_name,cat.adjust_type,u.display_name reviewer_name from adjustment_claim c join employee e on e.id=c.employee_id join evaluation_adjustment_category cat on cat.id=c.category_id left join sys_user u on u.id=c.reviewer_user_id where c.task_id=?";
    if(status!=null&&!status.isBlank()){sql+=" and c.status=?";args.add(status);}
    if(keyword!=null&&!keyword.isBlank()){sql+=" and (e.name like ? or e.employee_no like ?)";String value="%"+keyword.trim()+"%";args.add(value);args.add(value);}
    return db.queryForList(sql+" order by (c.status='SUBMITTED') desc,c.updated_at desc,c.id",args.toArray());
  }

  @Transactional
  public void review(Long claimId,String action,BigDecimal points,String comment,Long reviewer){
    var rows=db.queryForList("select c.*,t.period_type,t.period_key,t.status task_status,cat.max_points,cat.name category_name from adjustment_claim c join adjustment_task t on t.id=c.task_id join evaluation_adjustment_category cat on cat.id=c.category_id where c.id=? for update",claimId);
    if(rows.isEmpty())throw new BusinessException(404,"申报记录不存在");
    var claim=rows.get(0);
    if(!Set.of("PUBLISHED","CLOSED").contains(String.valueOf(claim.get("task_status"))))throw new BusinessException(409,"请先发布任务后再评定");
    if(!"SUBMITTED".equals(claim.get("status")))throw new BusinessException(409,"只有待评定申报可以评定");
    if("REJECT".equals(action)){
      if(comment==null||comment.isBlank())throw new BusinessException(400,"驳回必须填写理由");
      db.update("update adjustment_claim set status='REJECTED',awarded_points=null,reviewer_user_id=?,reviewed_at=now(),review_comment=? where id=?",reviewer,comment.trim(),claimId);
      return;
    }
    if(!"APPROVE".equals(action))throw new BusinessException(400,"不支持的评定动作");
    if(points==null||points.compareTo(BigDecimal.ZERO)<=0)throw new BusinessException(400,"通过时必须填写大于0的分值");
    BigDecimal max=claim.get("max_points")==null?null:new BigDecimal(String.valueOf(claim.get("max_points")));
    if(max!=null&&points.compareTo(max)>0)throw new BusinessException(400,"评分不能超过该类别单项上限 "+max.stripTrailingZeros().toPlainString());
    db.update("update adjustment_claim set status='APPROVED',awarded_points=?,reviewer_user_id=?,reviewed_at=now(),review_comment=? where id=?",points,reviewer,comment==null?null:comment.trim(),claimId);
    writeScore(claimId,db.queryForMap("select * from adjustment_claim where id=?",claimId),null);
  }

  @Transactional
  public Long adminEntry(Long taskId,List<Long> employeeIds,Long categoryId,String content,BigDecimal points,Long operator){
    var task=task(taskId,true);
    if(!"PUBLISHED".equals(task.get("status"))&&!"CLOSED".equals(task.get("status")))throw new BusinessException(409,"请先发布任务后再登记");
    var category=db.queryForList("select * from evaluation_adjustment_category where id=? and adjust_type=?",categoryId,task.get("adjust_type"));
    if(category.isEmpty())throw new BusinessException(400,"类别与任务类型不一致");
    if(points==null||points.compareTo(BigDecimal.ZERO)<=0)throw new BusinessException(400,"请填写大于0的分值");
    if(category.get(0).get("max_points")!=null&&points.compareTo(new BigDecimal(String.valueOf(category.get(0).get("max_points"))))>0)throw new BusinessException(400,"分值不能超过类别单项上限");
    Long first=null;
    for(Long employee:new LinkedHashSet<>(employeeIds)){
      if(db.queryForObject("select count(*) from adjustment_task_participant where task_id=? and employee_id=?",Integer.class,taskId,employee)==0)throw new BusinessException(400,"员工不在该任务参与范围");
      if(db.queryForObject("select count(*) from adjustment_claim where task_id=? and employee_id=? and category_id=?",Integer.class,taskId,employee,categoryId)>0)throw new BusinessException(409,"该员工在此类别已有申报或登记");
      db.update("insert into adjustment_claim(task_id,employee_id,category_id,content,source,status,awarded_points,reviewer_user_id,reviewed_at,review_comment,submitted_by) values(?,?,?,?,'ADMIN','APPROVED',?,?,now(),?,?)",taskId,employee,categoryId,content.trim(),points,operator,"管理员直接登记",operator);
      Long claimId=db.queryForObject("select last_insert_id()",Long.class);writeScore(claimId,db.queryForMap("select c.*,t.period_type,t.period_key from adjustment_claim c join adjustment_task t on t.id=c.task_id where c.id=?",claimId),operator);
      if(first==null)first=claimId;
    }
    return first;
  }

  private void writeScore(Long claimId,Map<String,Object> claim,Long operator){
    long employee=number(claim.get("employee_id")),taskId=number(claim.get("task_id")),categoryId=number(claim.get("category_id"));
    var task=db.queryForMap("select title,period_type,period_key,adjust_type,talent_batch_id from adjustment_task where id=?",taskId);
    var category=db.queryForMap("select name from evaluation_adjustment_category where id=?",categoryId);
    String periodType=String.valueOf(task.get("period_type")),periodKey=String.valueOf(task.get("period_key"));
    if(claim.get("awarded_points")==null)throw new BusinessException(400,"缺少评定分值");
    BigDecimal points=new BigDecimal(String.valueOf(claim.get("awarded_points")));
    if("MONTH".equals(periodType)){
      YearMonth month=YearMonth.parse(periodKey);
      if(evaluation.isLocked(employee,month)||revisions.pending(employee,month))throw new BusinessException(409,"目标月份评价已发布，无法再登记加减分；如需变更请走「修订与重开」");
    }else if(evaluation.isQuarterLocked(employee,periodKey))throw new BusinessException(409,"目标季度评价已发布，无法再登记加减分；如需变更请走「修订与重开」");
    String reason=task.get("title")+" · "+category.get("name")+"："+summarize(text(claim.get("content")));
    db.update("insert into score_adjustment(employee_id,period_month,period_type,period_key,adjustment_type,points,reason,source,category_id,task_id,claim_id,created_by) values(?,?,?,?,?,?,?,?,?,?,?,?)",
      employee,settleMonth(periodType,periodKey),periodType,periodKey,task.get("adjust_type"),points,reason,claim.get("source"),categoryId,taskId,claimId,operator==null?claim.get("reviewer_user_id"):operator);
    Long adjustment=db.queryForObject("select last_insert_id()",Long.class);
    db.update("update adjustment_claim set score_adjustment_id=? where id=?",adjustment,claimId);
    if("MONTH".equals(periodType))evaluation.refreshDraftIfPresent(employee,YearMonth.parse(periodKey));
    else evaluation.refreshQuarterIfPresent(employee,periodKey);
  }

  private String summarize(String content){if(content==null)return "";return content.length()<=80?content:content.substring(0,80)+"…";}

  @Transactional
  public void revoke(Long claimId,String reason,Long operator){
    if(reason==null||reason.isBlank())throw new BusinessException(400,"请填写撤销原因");
    var rows=db.queryForList("select * from adjustment_claim where id=? for update",claimId);
    if(rows.isEmpty())throw new BusinessException(404,"申报记录不存在");
    var claim=rows.get(0);
    if(!"APPROVED".equals(claim.get("status")))throw new BusinessException(409,"只有已计分申报可以撤销");
    if(claim.get("score_adjustment_id")!=null){
      var adjustment=db.queryForList("select * from score_adjustment where id=?",claim.get("score_adjustment_id"));
      db.update("delete from score_adjustment where id=?",claim.get("score_adjustment_id"));
      if(!adjustment.isEmpty()){
        long employee=number(adjustment.get(0).get("employee_id"));String periodType=String.valueOf(adjustment.get(0).get("period_type")),periodKey=String.valueOf(adjustment.get(0).get("period_key"));
        if("QUARTER".equals(periodType))evaluation.refreshQuarterIfPresent(employee,periodKey);
        else if(periodKey.matches("[0-9]{4}-[0-9]{2}"))evaluation.refreshDraftIfPresent(employee,YearMonth.parse(periodKey));
      }
    }
    db.update("update adjustment_claim set status='REVOKED',score_adjustment_id=null,review_comment=concat(coalesce(review_comment,''),? ) where id=?",reason.trim(),claimId);
  }

  @Transactional
  public Long submit(Long taskId,long employeeId,ClaimSubmission submission,String source,long operator){
    var task=task(taskId,false);
    if(!"PUBLISHED".equals(task.get("status")))throw new BusinessException(409,"任务未发布或已结束申报");
    LocalDateTime deadline=toDateTime(task.get("deadline"));
    if(deadline!=null&&deadline.isBefore(LocalDateTime.now()))throw new BusinessException(409,"申报已截止");
    if(db.queryForObject("select count(*) from adjustment_task_participant where task_id=? and employee_id=?",Integer.class,taskId,employeeId)==0)throw new BusinessException(403,"你不在该任务参与范围");
    if(db.queryForObject("select count(*) from adjustment_task_category where task_id=? and category_id=?",Integer.class,taskId,submission.categoryId())==0)throw new BusinessException(400,"该类别不在任务范围内");
    String content=submission.content()==null?"":submission.content().trim();
    if(content.isEmpty())throw new BusinessException(400,"请填写工作内容");
    var existing=db.queryForList("select * from adjustment_claim where task_id=? and employee_id=? and category_id=? for update",taskId,employeeId,submission.categoryId());
    if(!existing.isEmpty()){
      var claim=existing.get(0);
      if(!Set.of("SUBMITTED","REJECTED","WITHDRAWN").contains(claim.get("status")))throw new BusinessException(409,"该类别已评定，不能重复申报");
      db.update("update adjustment_claim set content=?,evidence_file_id=?,status='SUBMITTED',awarded_points=null,reviewer_user_id=null,reviewed_at=null,review_comment=null where id=?",content,submission.evidenceFileId(),claim.get("id"));
      return number(claim.get("id"));
    }
    int max=((Number)task.get("max_claims_per_employee")).intValue();
    Integer count=db.queryForObject("select count(*) from adjustment_claim where task_id=? and employee_id=? and status in ('SUBMITTED','APPROVED')",Integer.class,taskId,employeeId);
    if(count!=null&&count>=max)throw new BusinessException(400,"本任务最多申报 "+max+" 个类别");
    db.update("insert into adjustment_claim(task_id,employee_id,category_id,content,evidence_file_id,source,status,submitted_by) values(?,?,?,?,?,?,'SUBMITTED',?)",taskId,employeeId,submission.categoryId(),content,submission.evidenceFileId(),source,operator);
    return db.queryForObject("select last_insert_id()",Long.class);
  }

  @Transactional
  public void withdraw(Long claimId,long employeeId){
    var rows=db.queryForList("select c.*,t.status task_status,t.deadline from adjustment_claim c join adjustment_task t on t.id=c.task_id where c.id=? for update",claimId);
    if(rows.isEmpty())throw new BusinessException(404,"申报记录不存在");
    var claim=rows.get(0);
    if(number(claim.get("employee_id"))!=employeeId)throw new BusinessException(403,"只能撤回本人申报");
    if(!"PUBLISHED".equals(claim.get("task_status")))throw new BusinessException(409,"任务未处于申报中");
    if(!Set.of("SUBMITTED","REJECTED").contains(claim.get("status")))throw new BusinessException(409,"只有待评定或已驳回的申报可以撤回");
    db.update("update adjustment_claim set status='WITHDRAWN' where id=?",claimId);
  }

  public List<Map<String,Object>> myTasks(long employeeId,String periodType){
    var args=new ArrayList<Object>();args.add(employeeId);
    String sql="select t.*,b.name batch_name,p.employee_name_snapshot,(select count(*) from adjustment_claim c where c.task_id=t.id and c.employee_id=?) my_claim_count,(select count(*) from adjustment_claim c where c.task_id=t.id and c.employee_id=? and c.status='APPROVED') my_approved_count from adjustment_task t join adjustment_task_participant p on p.task_id=t.id and p.employee_id=? join talent_batch b on b.id=t.talent_batch_id where t.status='PUBLISHED'";
    args.add(employeeId);args.add(employeeId);
    if(periodType!=null&&!periodType.isBlank()){sql+=" and t.period_type=?";args.add(periodType);}
    var tasks=db.queryForList(sql+" order by t.period_key desc,t.id desc",args.toArray());
    for(var task:new ArrayList<>(tasks)){
      task.put("categories",db.queryForList("select c.id,c.name,c.description,c.suggested_points,c.max_points,(select cl.status from adjustment_claim cl where cl.task_id=? and cl.employee_id=? and cl.category_id=c.id) my_status,(select cl.awarded_points from adjustment_claim cl where cl.task_id=? and cl.employee_id=? and cl.category_id=c.id) my_points from adjustment_task_category tc join evaluation_adjustment_category c on c.id=tc.category_id where tc.task_id=? and c.enabled=true order by c.sort_order,c.id",task.get("id"),employeeId,task.get("id"),employeeId,task.get("id")));
    }
    return tasks;
  }

  public List<Map<String,Object>> myClaims(long employeeId){
    return db.queryForList("select c.*,t.title task_title,t.period_type,t.period_key,cat.name category_name from adjustment_claim c join adjustment_task t on t.id=c.task_id join evaluation_adjustment_category cat on cat.id=c.category_id where c.employee_id=? order by c.updated_at desc,c.id desc",employeeId);
  }

  public List<Map<String,Object>> employees(Long batchId,List<Long> businessUnitIds,List<Long> classIds,String keyword){
    var args=new ArrayList<Object>();
    var sql=new StringBuilder("select e.id,e.employee_no,e.name employee_name,b.name batch_name,bu.name business_unit_name,c.label class_name from employee e join talent_batch b on b.id=e.batch_id left join business_unit bu on bu.id=e.business_unit_id left join dictionary_item c on c.id=e.class_id where e.status='ACTIVE'");
    if(batchId!=null){sql.append(" and e.batch_id=?");args.add(batchId);}
    appendIn(sql,args,"e.business_unit_id",businessUnitIds);appendIn(sql,args,"e.class_id",classIds);
    if(keyword!=null&&!keyword.isBlank()){sql.append(" and (e.name like ? or e.employee_no like ?)");String value="%"+keyword.trim()+"%";args.add(value);args.add(value);}
    return db.queryForList(sql+" order by e.employee_no",args.toArray());
  }

  public Map<String,Object> previewScope(Long owningBatch,Scope scope,int limit){
    List<Long> ids=resolveScope(owningBatch,scope,false);
    Map<String,Object> preview=new LinkedHashMap<>();
    preview.put("count",ids.size());preview.put("scopeMode",ids.isEmpty()?"EMPTY":scopeMode(scope));
    if(ids.isEmpty()){preview.put("employees",List.of());return preview;}
    var args=new ArrayList<Object>(ids);args.add(Math.max(1,Math.min(limit,50)));
    preview.put("employees",db.queryForList("select e.id,e.employee_no,e.name employee_name,b.name batch_name,bu.name business_unit_name,c.label class_name from employee e join talent_batch b on b.id=e.batch_id left join business_unit bu on bu.id=e.business_unit_id left join dictionary_item c on c.id=e.class_id where e.id in ("+String.join(",",Collections.nCopies(ids.size(),"?"))+") order by e.employee_no limit ?",args.toArray()));
    return preview;
  }

  private String encode(Object value){try{return value==null?null:json.writeValueAsString(value);}catch(Exception error){throw new IllegalStateException(error);}}
  private LocalDateTime toDateTime(Object value){
    if(value==null)return null;
    if(value instanceof LocalDateTime time)return time;
    if(value instanceof java.sql.Timestamp timestamp)return timestamp.toLocalDateTime();
    if(value instanceof java.sql.Date date)return date.toLocalDate().atStartOfDay();
    return LocalDateTime.parse(String.valueOf(value).replace(' ','T'));
  }
}
