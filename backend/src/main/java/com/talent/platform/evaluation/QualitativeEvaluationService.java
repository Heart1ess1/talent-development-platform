package com.talent.platform.evaluation;

import com.talent.platform.common.BusinessException;
import com.talent.platform.master.QualitativeTagDictionary;
import com.talent.platform.schedule.ScheduleService;
import com.talent.platform.schedule.TimeWindow;
import com.talent.platform.security.SecurityUtils;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.*;

/**
 * 定性评价打分（月度与季度同构，靠 task_type 区分）。
 * 任务复用 evaluation_rating_task / evaluation_quarter_rating_task（component_type='QUALITATIVE'、scope_id=0），
 * 四维明细写 qualitative_review / qualitative_review_score。
 * 板块平衡与进综合分属于算分阶段（M4），本类只负责打分写入与回读。
 */
@Service
public class QualitativeEvaluationService {
  public static final String MONTH="MONTH",QUARTER="QUARTER";
  public static final List<String> DIMENSION_ORDER=List.of("PROFESSIONAL","SITE_SERVICE","INNOVATION","HSE");
  private final JdbcTemplate db;
  private final EvaluationService evaluation;
  private final EvaluationAssignmentService assignments;
  private final ScheduleService schedules;

  public QualitativeEvaluationService(JdbcTemplate db,EvaluationService evaluation,EvaluationAssignmentService assignments,ScheduleService schedules){
    this.db=db;this.evaluation=evaluation;this.assignments=assignments;this.schedules=schedules;
  }

  public record DimensionScoreInput(String dimensionCode,BigDecimal score){}

  /** 评分页取数：任务、方案四维子权重、我这名评分人已填的分与是否可打标签。 */
  public Map<String,Object> task(String period,long taskId){
    boolean quarter=QUARTER.equalsIgnoreCase(period);
    String taskType=quarter?QUARTER:MONTH;
    Map<String,Object> row=quarter?quarterTask(taskId):monthTask(taskId);
    long employeeId=number(row.get("employee_id")),userId=SecurityUtils.current().id();
    Map<String,Object> scheme=quarter?evaluation.quarterSchemeFor(employeeId,String.valueOf(row.get("period_key"))):evaluation.schemeFor(employeeId,YearMonth.from(toDate(row.get("period_month"))));
    Long schemeId=scheme.get("id") instanceof Number value?value.longValue():null;
    Map<String,BigDecimal> mine=myScores(taskType,taskId,userId);
    List<Map<String,Object>> dimensions=new ArrayList<>();
    if(schemeId!=null)for(var dimension:db.queryForList("select dimension_code dimensionCode,label,weight from score_scheme_qualitative_dimension where scheme_id=? order by sort_order,dimension_code",schemeId)){
      var item=new LinkedHashMap<String,Object>(dimension);item.put("score",mine.get(String.valueOf(dimension.get("dimensionCode"))));dimensions.add(item);
    }
    boolean locked=truthy(row.get("locked"));
    boolean reviewer=isReviewer(quarter,taskId,userId);
    boolean open=!locked&&!isClosed(row)&&withinWindow(quarter,taskId,row,employeeId,userId);
    boolean tagEnabled=schemeId!=null&&canTag(schemeId,userId);
    Map<String,Object> review=myReview(taskType,taskId,userId);
    var result=new LinkedHashMap<String,Object>();
    result.put("taskId",taskId);result.put("period",taskType);result.put("employeeId",employeeId);
    result.put("employeeName",row.get("employee_name"));result.put("employeeNo",row.get("employee_no"));
    result.put("dueAt",row.get("due_at"));result.put("locked",locked);result.put("taskStatus",row.get("task_status"));
    result.put("reviewer",reviewer);result.put("submittable",reviewer&&open);
    result.put("tagEnabled",tagEnabled);
    result.put("availableTags",tagEnabled?tagCatalog():List.of());
    result.put("myTags",myTags(taskType,taskId,userId));
    result.put("dimensions",dimensions);
    result.put("comment",review.get("comment"));result.put("totalScore",review.get("totalScore"));
    result.put("revision",review.get("revision"));result.put("submittedAt",review.get("submittedAt"));
    return result;
  }

  /** 提交四维得分：四维必须齐全且 0~100，子权重在提交时快照进明细。 */
  @Transactional
  public Map<String,Object> submit(String period,long taskId,List<DimensionScoreInput> scores,String comment){
    boolean quarter=QUARTER.equalsIgnoreCase(period);
    String taskType=quarter?QUARTER:MONTH;
    Map<String,Object> row=quarter?quarterTask(taskId):monthTask(taskId);
    long employeeId=number(row.get("employee_id")),userId=SecurityUtils.current().id();
    if(!isReviewer(quarter,taskId,userId))throw new BusinessException(403,"该评分任务未分配给当前用户");
    if(truthy(row.get("locked")))throw new BusinessException(409,quarter?"季度结果已发布，请由管理员重开后修改":"该月结果已发布，请由管理员重开后修改");
    if(isClosed(row))throw new BusinessException(409,"该评分任务已关闭");
    Map<String,Object> scheme=quarter?evaluation.quarterSchemeFor(employeeId,String.valueOf(row.get("period_key"))):evaluation.schemeFor(employeeId,YearMonth.from(toDate(row.get("period_month"))));
    Long schemeId=scheme.get("id") instanceof Number value?value.longValue():null;
    List<Map<String,Object>> dimensions=schemeId==null?List.of():db.queryForList("select dimension_code dimensionCode,weight from score_scheme_qualitative_dimension where scheme_id=? order by sort_order,dimension_code",schemeId);
    if(dimensions.isEmpty())throw new BusinessException(400,"当前方案未配置定性评价四项子权重，请联系管理员重新应用模板");
    Map<String,BigDecimal> submitted=new LinkedHashMap<>();
    for(DimensionScoreInput input:scores==null?List.<DimensionScoreInput>of():scores){
      if(input==null||input.dimensionCode()==null||input.dimensionCode().isBlank())throw new BusinessException(400,"请填写定性评价的评分项");
      String code=input.dimensionCode().trim().toUpperCase(Locale.ROOT);
      if(submitted.put(code,input.score())!=null)throw new BusinessException(400,"定性评价评分项不能重复");
    }
    Map<String,BigDecimal> values=new LinkedHashMap<>();
    BigDecimal total=BigDecimal.ZERO;
    for(var dimension:dimensions){
      String code=String.valueOf(dimension.get("dimensionCode"));
      BigDecimal score=submitted.get(code);
      if(score==null)throw new BusinessException(400,"请完整填写定性评价四项得分："+String.join("、",DIMENSION_ORDER));
      if(score.compareTo(BigDecimal.ZERO)<0||score.compareTo(new BigDecimal("100"))>0)throw new BusinessException(400,"定性评价各项得分必须在 0~100 之间");
      values.put(code,score);
      total=total.add(score.multiply(decimal(dimension.get("weight"))).divide(new BigDecimal("100"),8,RoundingMode.HALF_UP));
    }
    if(submitted.keySet().stream().anyMatch(code->!values.containsKey(code)))throw new BusinessException(400,"存在不认识的定性评价评分项");
    if(quarter){
      Object due=row.get("due_at");
      if(due!=null&&TimeWindow.now().isAfter(TimeWindow.time(due)))throw new BusinessException(400,"季度定性评分已截止，请申请补评分机会");
    }else{
      var personal=schedules.evaluationOpportunity(employeeId,YearMonth.from(toDate(row.get("period_month"))),EvaluationAssignmentService.QUALITATIVE,0L,userId);
      schedules.consume(personal==null?null:personal.get("id"));
    }
    BigDecimal totalScore=total.setScale(2,RoundingMode.HALF_UP);
    String normalizedComment=comment==null||comment.isBlank()?null:comment.trim();
    List<Long> existing=db.queryForList("select id from qualitative_review where task_type=? and task_id=? and reviewer_user_id=?",Long.class,taskType,taskId,userId);
    Long reviewId=existing.isEmpty()?null:existing.get(0);
    if(reviewId==null){
      db.update("insert into qualitative_review(task_type,task_id,reviewer_user_id,total_score,revision,comment) values(?,?,?,?,1,?)",taskType,taskId,userId,totalScore,normalizedComment);
      reviewId=db.queryForObject("select last_insert_id()",Long.class);
    }else{
      db.update("update qualitative_review set total_score=?,revision=revision+1,comment=?,submitted_at=now() where id=?",totalScore,normalizedComment,reviewId);
      db.update("delete from qualitative_review_score where review_id=?",reviewId);
    }
    for(var dimension:dimensions){
      String code=String.valueOf(dimension.get("dimensionCode"));
      BigDecimal score=values.get(code),weight=decimal(dimension.get("weight"));
      db.update("insert into qualitative_review_score(review_id,dimension_code,score,weight,weighted) values(?,?,?,?,?)",reviewId,code,score,weight,score.multiply(weight).divide(new BigDecimal("100"),4,RoundingMode.HALF_UP));
    }
    var result=new LinkedHashMap<String,Object>();
    result.put("reviewId",reviewId);result.put("totalScore",totalScore);
    result.put("revision",db.queryForObject("select revision from qualitative_review where id=?",Integer.class,reviewId));
    return result;
  }

  public record TagInput(String tagKind,Long tagItemId){}

  /**
   * 打画像标签：只覆盖写 qualitative_review_tag，不动 total_score 与四维明细，因此对综合分与 ABC 分档零影响。
   * 资格三重校验：是本任务 ACTIVE 评分人、命中角色至少一个 tag_enabled、已提交过四维得分（标签挂在“谁打的”上）。
   */
  @Transactional
  public Map<String,Object> saveTags(String period,long taskId,List<TagInput> tags){
    boolean quarter=QUARTER.equalsIgnoreCase(period);
    String taskType=quarter?QUARTER:MONTH;
    Map<String,Object> row=quarter?quarterTask(taskId):monthTask(taskId);
    long employeeId=number(row.get("employee_id")),userId=SecurityUtils.current().id();
    if(!isReviewer(quarter,taskId,userId))throw new BusinessException(403,"该评分任务未分配给当前用户");
    if(truthy(row.get("locked")))throw new BusinessException(409,quarter?"季度结果已发布，请由管理员重开后修改":"该月结果已发布，请由管理员重开后修改");
    if(isClosed(row))throw new BusinessException(409,"该评分任务已关闭");
    Map<String,Object> scheme=quarter?evaluation.quarterSchemeFor(employeeId,String.valueOf(row.get("period_key"))):evaluation.schemeFor(employeeId,YearMonth.from(toDate(row.get("period_month"))));
    Long schemeId=scheme.get("id") instanceof Number value?value.longValue():null;
    if(schemeId==null||!canTag(schemeId,userId))throw new BusinessException(403,"当前角色只做四维打分，不能打画像标签");
    if(!withinWindow(quarter,taskId,row,employeeId,userId))throw new BusinessException(400,"本周期定性评价已截止，请先申请补评分机会");
    Long reviewId=reviewId(taskType,taskId,userId);
    if(reviewId==null)throw new BusinessException(409,"请先提交四维得分，再打画像标签");
    Map<Long,String> selected=new LinkedHashMap<>();
    int positive=0,negative=0;
    for(TagInput input:tags==null?List.<TagInput>of():tags){
      if(input==null||input.tagItemId()==null)throw new BusinessException(400,"请选择要打的标签");
      String typeCode=QualitativeTagDictionary.typeCode(input.tagKind());
      if(typeCode==null)throw new BusinessException(400,"标签方向只能是正向或反向");
      if(selected.put(input.tagItemId(),typeCode)!=null)throw new BusinessException(400,"同一个标签不能重复选择");
      if(QualitativeTagDictionary.POSITIVE.equals(QualitativeTagDictionary.kind(typeCode)))positive++;else negative++;
    }
    if(positive>QualitativeTagDictionary.MAX_PER_KIND)throw new BusinessException(400,"正向标签最多选择 "+QualitativeTagDictionary.MAX_PER_KIND+" 个");
    if(negative>QualitativeTagDictionary.MAX_PER_KIND)throw new BusinessException(400,"反向标签最多选择 "+QualitativeTagDictionary.MAX_PER_KIND+" 个");
    if(!selected.isEmpty()){
      String marks=String.join(",",Collections.nCopies(selected.size(),"?"));
      var rows=db.queryForList("select id,type_code,label from dictionary_item where id in ("+marks+") and enabled=true",selected.keySet().toArray());
      if(rows.size()!=selected.size())throw new BusinessException(400,"存在已停用或不存在的标签，请刷新后重试");
      for(var item:rows){
        String typeCode=String.valueOf(item.get("type_code"));
        if(!typeCode.equals(selected.get(number(item.get("id")))))throw new BusinessException(400,"标签方向与所选标签不一致："+item.get("label"));
      }
    }
    db.update("delete from qualitative_review_tag where review_id=?",reviewId);
    for(var entry:selected.entrySet())
      db.update("insert into qualitative_review_tag(review_id,tag_item_id,tag_kind) values(?,?,?)",reviewId,entry.getKey(),QualitativeTagDictionary.kind(entry.getValue()));
    var result=new LinkedHashMap<String,Object>();
    result.put("reviewId",reviewId);result.put("positive",positive);result.put("negative",negative);
    result.put("tags",myTags(taskType,taskId,userId));
    return result;
  }

  /**
   * 导出用：某周期全部员工的画像标签，按方向合并去重后用“、”连接（同一标签多人打只出现一次）。
   * 标签不计分，导出只做展示列。
   */
  public Map<Long,Map<String,String>> periodTagText(String period,String periodKey){
    boolean quarter=QUARTER.equalsIgnoreCase(period);
    Object periodValue=quarter?periodKey:YearMonth.parse(periodKey).atDay(1);
    var rows=db.queryForList("""
      select t.employee_id,rt.tag_kind,di.label
      from qualitative_review r join qualitative_review_tag rt on rt.review_id=r.id
      join dictionary_item di on di.id=rt.tag_item_id
      join %s t on t.id=r.task_id
      where r.task_type=? and t.component_type='QUALITATIVE' and %s=?
      order by t.employee_id,rt.tag_kind,di.sort_order,di.label
      """.formatted(quarter?"evaluation_quarter_rating_task":"evaluation_rating_task",quarter?"t.period_key":"t.period_month"),quarter?QUARTER:MONTH,periodValue);
    Map<Long,Map<String,LinkedHashSet<String>>> grouped=new LinkedHashMap<>();
    for(var row:rows)grouped.computeIfAbsent(number(row.get("employee_id")),ignored->new HashMap<>())
      .computeIfAbsent(String.valueOf(row.get("tag_kind")),ignored->new LinkedHashSet<>()).add(String.valueOf(row.get("label")));
    Map<Long,Map<String,String>> result=new LinkedHashMap<>();
    grouped.forEach((employeeId,kinds)->{
      var text=new LinkedHashMap<String,String>();
      kinds.forEach((kind,labels)->text.put(kind,String.join("、",labels)));
      result.put(employeeId,text);
    });
    return result;
  }

  /** 定性明细：聚合口径（raw / 板块均值 / 样本数 / k / final）对所有可见人一致，各评分人四维明细由调用方按权限裁剪。 */
  public Map<String,Object> detail(String period,long employeeId,YearMonth month,String quarter){
    boolean isQuarter=QUARTER.equalsIgnoreCase(period);
    String taskType=isQuarter?QUARTER:MONTH;
    Object periodValue=isQuarter?quarter:month.atDay(1);
    Map<String,Object> scheme=isQuarter?evaluation.quarterSchemeFor(employeeId,quarter):evaluation.schemeFor(employeeId,month);
    BigDecimal k=scheme.get("qualitative_adjust_k")==null?BigDecimal.ONE:new BigDecimal(String.valueOf(scheme.get("qualitative_adjust_k")));
    QualitativeScoreService.PeriodScore score=QualitativeScoreService.periodScores(db,taskType,periodValue).get(employeeId);
    var result=new LinkedHashMap<String,Object>();
    result.put("employeeId",employeeId);result.put("period",taskType);result.put("periodKey",isQuarter?quarter:month.toString());
    result.put("schemeId",scheme.get("id"));result.put("adjustK",k);result.put("maxScore",scheme.get("qualitative_max_score"));
    result.put("businessUnitId",score==null?null:score.businessUnitId());
    result.put("businessUnitName",QualitativeScoreService.unitLabel(score));
    result.put("rawScore",score==null?null:score.raw());
    result.put("classAverage",score==null?null:score.classAverage());
    result.put("sampleCount",score==null?0:score.sampleCount());
    result.put("submittedCount",score==null?0:score.submitted());
    result.put("requiredCount",score==null?0:score.required());
    result.put("finalScore",score==null?null:QualitativeScoreService.balanceFinal(score.raw(),score.classAverage(),k));
    result.put("reviewers",reviewers(isQuarter,employeeId,periodValue));
    return result;
  }

  private List<Map<String,Object>> reviewers(boolean quarter,long employeeId,Object periodValue){
    String taskSql=quarter
      ?"select id from evaluation_quarter_rating_task where employee_id=? and component_type='QUALITATIVE' and period_key=?"
      :"select id from evaluation_rating_task where employee_id=? and component_type='QUALITATIVE' and period_month=?";
    var tasks=db.queryForList(taskSql,Long.class,employeeId,periodValue);
    if(tasks.isEmpty())return List.of();
    long taskId=tasks.get(0);
    var result=new ArrayList<Map<String,Object>>();
    for(var row:db.queryForList("select r.reviewer_user_id,u.display_name,r.total_score,r.comment,r.revision,r.submitted_at from qualitative_review r join sys_user u on u.id=r.reviewer_user_id where r.task_type=? and r.task_id=? order by u.display_name,u.id",quarter?QUARTER:MONTH,taskId)){
      var item=new LinkedHashMap<String,Object>();
      item.put("reviewerUserId",row.get("reviewer_user_id"));item.put("reviewerName",row.get("display_name"));
      item.put("totalScore",row.get("total_score"));item.put("comment",row.get("comment"));
      item.put("revision",row.get("revision"));item.put("submittedAt",row.get("submitted_at"));
      item.put("dimensions",db.queryForList("select s.dimension_code dimensionCode,s.score,s.weight,s.weighted from qualitative_review_score s join qualitative_review r on r.id=s.review_id where r.task_type=? and r.task_id=? and r.reviewer_user_id=? order by s.dimension_code",quarter?QUARTER:MONTH,taskId,row.get("reviewer_user_id")));
      item.put("tags",db.queryForList("""
        select rt.tag_item_id tagItemId,rt.tag_kind tagKind,di.label
        from qualitative_review_tag rt join qualitative_review r on r.id=rt.review_id
        join dictionary_item di on di.id=rt.tag_item_id
        where r.task_type=? and r.task_id=? and r.reviewer_user_id=? order by rt.tag_kind,di.sort_order,di.label
        """,quarter?QUARTER:MONTH,taskId,row.get("reviewer_user_id")));
      result.add(item);
    }
    return result;
  }

  /**
   * 画像「综合评价 · 定性评价与标签」：按周期倒序聚合，标签取并集并保留来源评分人与周期（方案 §7）。
   * 数据范围 SELF（员工本人）只返回已发布周期，与管理端画像列表口径一致。
   */
  public List<Map<String,Object>> portrait(long employeeId,int limit){
    int size=Math.min(Math.max(limit,1),24);
    var tasks=new ArrayList<>(db.queryForList("""
      select 'MONTH' task_type,date_format(t.period_month,'%Y-%m') period_key,t.id from evaluation_rating_task t where t.employee_id=? and t.component_type='QUALITATIVE'
      union all
      select 'QUARTER',t.period_key,t.id from evaluation_quarter_rating_task t where t.employee_id=? and t.component_type='QUALITATIVE'
      """,employeeId,employeeId));
    var seen=new LinkedHashSet<String>();
    tasks.removeIf(row->!seen.add(row.get("task_type")+"|"+row.get("period_key")));
    tasks.sort(Comparator.comparing((Map<String,Object> row)->periodOrder(String.valueOf(row.get("period_key")))).reversed());
    boolean restricted="SELF".equals(SecurityUtils.current().dataScope());
    var result=new ArrayList<Map<String,Object>>();
    for(var task:tasks){
      if(result.size()>=size)break;
      boolean quarter=QUARTER.equals(String.valueOf(task.get("task_type")));
      String taskType=quarter?QUARTER:MONTH,periodKey=String.valueOf(task.get("period_key"));
      long taskId=number(task.get("id"));
      boolean published=published(taskType,employeeId,periodKey);
      if(restricted&&!published)continue;
      Object periodValue=quarter?periodKey:YearMonth.parse(periodKey).atDay(1);
      QualitativeScoreService.PeriodScore score=QualitativeScoreService.periodScores(db,taskType,periodValue).get(employeeId);
      BigDecimal k=adjustK(employeeId,quarter,periodKey);
      var item=new LinkedHashMap<String,Object>();
      item.put("period",taskType);item.put("periodKey",periodKey);item.put("published",published);
      item.put("adjustK",k);item.put("businessUnitName",QualitativeScoreService.unitLabel(score));
      item.put("rawScore",score==null?null:score.raw());
      item.put("classAverage",score==null?null:score.classAverage());
      item.put("finalScore",score==null?null:QualitativeScoreService.balanceFinal(score.raw(),score.classAverage(),k));
      item.put("sampleCount",score==null?0:score.sampleCount());
      item.put("submittedCount",score==null?0:score.submitted());
      item.put("requiredCount",score==null?0:score.required());
      item.put("dimensions",db.queryForList("""
        select s.dimension_code dimensionCode,round(avg(s.score),2) score
        from qualitative_review_score s join qualitative_review r on r.id=s.review_id
        where r.task_type=? and r.task_id=? group by s.dimension_code order by s.dimension_code
        """,taskType,taskId));
      item.put("positiveTags",tags(taskType,taskId,QualitativeTagDictionary.POSITIVE));
      item.put("negativeTags",tags(taskType,taskId,QualitativeTagDictionary.NEGATIVE));
      result.add(item);
    }
    return result;
  }

  private String periodOrder(String periodKey){
    try{
      if(periodKey!=null&&periodKey.contains("-Q")){
        String[] parts=periodKey.split("-Q");
        return parts[0]+String.format("%02d",Integer.parseInt(parts[1])*3);
      }
      return periodKey==null?"":periodKey.replace("-","");
    }catch(NumberFormatException ignored){return periodKey==null?"":periodKey;}
  }

  /** 单个方向的标签并集：同一标签被多人打时保留全部来源评分人。 */
  private List<Map<String,Object>> tags(String taskType,long taskId,String kind){
    return db.queryForList("""
      select rt.tag_item_id tagItemId,di.label,u.display_name reviewerName,u.id reviewerUserId
      from qualitative_review_tag rt join qualitative_review r on r.id=rt.review_id
      join dictionary_item di on di.id=rt.tag_item_id join sys_user u on u.id=r.reviewer_user_id
      where r.task_type=? and r.task_id=? and rt.tag_kind=? order by di.sort_order,di.label,u.display_name,u.id
      """,taskType,taskId,kind);
  }

  private boolean published(String taskType,long employeeId,String periodKey){
    Integer count=db.queryForObject("select count(*) from score_summary where employee_id=? and summary_type=? and period_key=? and status='PUBLISHED'",Integer.class,employeeId,taskType,periodKey);
    return count!=null&&count>0;
  }

  private BigDecimal adjustK(long employeeId,boolean quarter,String periodKey){
    try{
      Map<String,Object> scheme=quarter?evaluation.quarterSchemeFor(employeeId,periodKey):evaluation.schemeFor(employeeId,YearMonth.parse(periodKey));
      Object value=scheme.get("qualitative_adjust_k");
      return value==null?BigDecimal.ONE:new BigDecimal(String.valueOf(value));
    }catch(BusinessException ignored){return BigDecimal.ONE;}
  }

  private Map<String,Object> monthTask(long taskId){
    var rows=db.queryForList("""
      select t.id,t.employee_id,t.period_month,t.component_type,t.due_at,t.status task_status,
        e.employee_no,e.name employee_name,
        exists(select 1 from score_summary ss where ss.employee_id=t.employee_id and ss.summary_type='MONTH' and ss.period_key=date_format(t.period_month,'%Y-%m') and ss.status='PUBLISHED') and not exists(select 1 from evaluation_revision_member rm join evaluation_revision_group rg on rg.id=rm.group_id where rm.employee_id=t.employee_id and rm.period_key=date_format(t.period_month,'%Y-%m') and rm.summary_type='MONTH' and rg.status='DRAFT') locked
      from evaluation_rating_task t join employee e on e.id=t.employee_id where t.id=? and t.component_type='QUALITATIVE'
      """,taskId);
    if(rows.isEmpty())throw new BusinessException(404,"定性评价任务不存在");
    return new LinkedHashMap<>(rows.get(0));
  }

  private Map<String,Object> quarterTask(long taskId){
    var rows=db.queryForList("""
      select t.id,t.employee_id,t.period_key,t.component_type,t.due_at,t.status task_status,
        e.employee_no,e.name employee_name,
        exists(select 1 from score_summary ss where ss.employee_id=t.employee_id and ss.summary_type='QUARTER' and ss.period_key=t.period_key and ss.status='PUBLISHED') locked
      from evaluation_quarter_rating_task t join employee e on e.id=t.employee_id where t.id=? and t.component_type='QUALITATIVE'
      """,taskId);
    if(rows.isEmpty())throw new BusinessException(404,"定性评价任务不存在");
    return new LinkedHashMap<>(rows.get(0));
  }

  private boolean isReviewer(boolean quarter,long taskId,long userId){
    String sql=quarter
      ?"select count(*) from evaluation_quarter_rating_reviewer r where r.task_id=? and r.reviewer_user_id=? and r.status='ACTIVE'"
      :"select count(*) from evaluation_rating_reviewer r where r.task_id=? and r.reviewer_user_id=? and r.status='ACTIVE'";
    Integer count=db.queryForObject(sql,Integer.class,taskId,userId);
    return count!=null&&count>0;
  }

  private boolean isClosed(Map<String,Object> row){return "CLOSED".equals(String.valueOf(row.get("task_status")));}

  /** 月度沿用既有"补评分机会"口径；季度只按截止时间判断。 */
  private boolean withinWindow(boolean quarter,long taskId,Map<String,Object> row,long employeeId,long userId){
    if(quarter)return row.get("due_at")==null||!TimeWindow.now().isAfter(TimeWindow.time(row.get("due_at")));
    try{return schedules.evaluationOpportunity(employeeId,YearMonth.from(toDate(row.get("period_month"))),EvaluationAssignmentService.QUALITATIVE,0L,userId)!=null
      ||row.get("due_at")==null||!TimeWindow.now().isAfter(TimeWindow.time(row.get("due_at")));}
    catch(BusinessException ignored){return false;}
  }

  /** 可选标签：只取字典里启用的项，方向由 type_code 决定，正/反向互不互斥。 */
  private List<Map<String,Object>> tagCatalog(){
    var result=new ArrayList<Map<String,Object>>();
    for(var row:db.queryForList("select id,type_code,label from dictionary_item where type_code in (?,?) and enabled=true order by type_code,sort_order,label,id",QualitativeTagDictionary.POSITIVE_TYPE,QualitativeTagDictionary.NEGATIVE_TYPE)){
      var item=new LinkedHashMap<String,Object>();
      item.put("tagItemId",row.get("id"));item.put("tagKind",QualitativeTagDictionary.kind(String.valueOf(row.get("type_code"))));item.put("label",row.get("label"));
      result.add(item);
    }
    return result;
  }

  private List<Map<String,Object>> myTags(String taskType,long taskId,long userId){
    return db.queryForList("""
      select rt.tag_item_id tagItemId,rt.tag_kind tagKind,di.label
      from qualitative_review_tag rt join qualitative_review r on r.id=rt.review_id
      join dictionary_item di on di.id=rt.tag_item_id
      where r.task_type=? and r.task_id=? and r.reviewer_user_id=? order by rt.tag_kind,di.sort_order,di.label
      """,taskType,taskId,userId);
  }

  private Long reviewId(String taskType,long taskId,long userId){
    var rows=db.queryForList("select id from qualitative_review where task_type=? and task_id=? and reviewer_user_id=?",Long.class,taskType,taskId,userId);
    return rows.isEmpty()?null:rows.get(0);
  }

  private Map<String,BigDecimal> myScores(String taskType,long taskId,long userId){
    Map<String,BigDecimal> scores=new LinkedHashMap<>();
    for(var row:db.queryForList("select s.dimension_code,s.score from qualitative_review_score s join qualitative_review r on r.id=s.review_id where r.task_type=? and r.task_id=? and r.reviewer_user_id=?",taskType,taskId,userId))
      scores.put(String.valueOf(row.get("dimension_code")),decimal(row.get("score")));
    return scores;
  }

  private Map<String,Object> myReview(String taskType,long taskId,long userId){
    var rows=db.queryForList("select total_score,comment,revision,submitted_at from qualitative_review where task_type=? and task_id=? and reviewer_user_id=?",taskType,taskId,userId);
    var result=new LinkedHashMap<String,Object>();
    if(rows.isEmpty())return result;
    var row=rows.get(0);
    result.put("totalScore",decimal(row.get("total_score")));result.put("comment",row.get("comment"));
    result.put("revision",row.get("revision"));result.put("submittedAt",row.get("submitted_at"));
    return result;
  }

  /** 标签能力取并集：当前账号命中的方案角色里，任一 tag_enabled=true 即可打标签（技能导师/技管导师都映射到系统角色 MENTOR）。 */
  private boolean canTag(long schemeId,long userId){
    Integer count=db.queryForObject("""
      select count(*) from score_scheme_qualitative_role r join sys_user_role u on u.user_id=?
        and u.role_code=case when r.role_code in ('SKILL_MENTOR','TECH_MANAGER') then 'MENTOR' else r.role_code end
      where r.scheme_id=? and r.tag_enabled=true
      """,Integer.class,userId,schemeId);
    return count!=null&&count>0;
  }

  private boolean truthy(Object value){return Boolean.TRUE.equals(value)||value instanceof Number number&&number.intValue()!=0;}
  private long number(Object value){return ((Number)value).longValue();}
  private BigDecimal decimal(Object value){return value==null?BigDecimal.ZERO:new BigDecimal(String.valueOf(value));}
  private java.time.LocalDate toDate(Object value){if(value instanceof java.time.LocalDate date)return date;if(value instanceof java.sql.Date date)return date.toLocalDate();if(value instanceof java.sql.Timestamp stamp)return stamp.toLocalDateTime().toLocalDate();return java.time.LocalDate.parse(String.valueOf(value).substring(0,10));}
}
