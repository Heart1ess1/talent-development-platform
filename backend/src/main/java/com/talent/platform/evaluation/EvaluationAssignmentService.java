package com.talent.platform.evaluation;

import com.talent.platform.common.BusinessException;
import com.talent.platform.security.SecurityUtils;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.*;

@Service
public class EvaluationAssignmentService {
  /** 需要生成评分任务的人工评分项（八维）。 */
  public static final Set<String> MANUAL_COMPONENTS=Set.of("STATION","SKILL_MENTOR","TECH_MANAGER","AREA_MANAGER","CLASS_TEACHER");
  private static final List<String> COMPONENT_ORDER=List.of("STATION","SKILL_MENTOR","TECH_MANAGER","AREA_MANAGER","CLASS_TEACHER");
  /** 定性评价（第九维）：一条任务对应多个角色，不是"一维一角色"，因此单独常量。角色码取系统角色码：技能导师与技管老师都落在 MENTOR。 */
  public static final String QUALITATIVE="QUALITATIVE";
  public static final List<String> QUALITATIVE_ROLES=List.of("STATION_MANAGER","AREA_MANAGER","MENTOR","TRAINING_ADMIN");
  /** 概览在五个人工项之外补一项定性评价；评分范围规则仍只覆盖五个人工项。 */
  private static final List<String> OVERVIEW_COMPONENTS=List.of("STATION","SKILL_MENTOR","TECH_MANAGER","AREA_MANAGER","CLASS_TEACHER",QUALITATIVE);
  private static final Set<String> TARGET_TYPES=Set.of("ALL","BATCH","BUSINESS_UNIT");
  /** 例外清单判定：自动匹配到有效评分人的任务默认不展示。 */
  public static final String ASSIGNED="ASSIGNED",UNASSIGNED="UNASSIGNED",CONFLICT="CONFLICT",CLOSED="CLOSED";
  /** 方案 due_at 已过期、自动生成回落到周期末时写入操作日志的动作名，可在审计日志里直接检索。 */
  public static final String DUE_AT_EXPIRED_ACTION="DUE_AT_EXPIRED_FALLBACK";
  private static final java.time.format.DateTimeFormatter DEADLINE_TEXT=java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
  private static final org.slf4j.Logger log=org.slf4j.LoggerFactory.getLogger(EvaluationAssignmentService.class);
  private final JdbcTemplate db;
  private final EvaluationService evaluation;

  public EvaluationAssignmentService(JdbcTemplate db,EvaluationService evaluation){this.db=db;this.evaluation=evaluation;}

  @Transactional
  public int generateScheduled(YearMonth month,com.talent.platform.schedule.TimeWindow window){return generateScheduled(month,window,null,null);}

  @Transactional
  public int generateScheduled(YearMonth month,com.talent.platform.schedule.TimeWindow window,LocalDate baseDate,Integer offsetDays){int created=generateMonth(month,window.endsAt(),SecurityUtils.current().id(),false);db.update("update evaluation_rating_task set starts_at=?,due_at=?,schedule_mode=?,base_date=?,offset_days=? where period_month=? and starts_at is null",window.startsAt(),window.endsAt(),window.mode(),baseDate,offsetDays,month.atDay(1));return created;}

  @Transactional
  public int generateMonth(YearMonth month,LocalDateTime dueAt){return generateMonth(month,dueAt,SecurityUtils.current().id(),false);}

  /** 系统/方案发布场景可显式指定操作人，避免依赖登录上下文。 */
  @Transactional
  public int generateMonth(YearMonth month,LocalDateTime dueAt,long operator){return generateMonth(month,dueAt,operator,false);}

  /**
   * automatic=true 表示定时/自动发布触发的生成：方案 due_at 已过期时回落到本周期最后一天 23:59:59 并写告警；
   * 手动生成（automatic=false）遇到同样的过期配置直接报错，由管理员先重设整场截止时间，不做静默兜底。
   */
  @Transactional
  public int generateMonth(YearMonth month,LocalDateTime dueAt,long operator,boolean automatic){
    int created=0;Set<String> warned=new HashSet<>();
    for(var employee:db.queryForList("select id,mentor_user_id,skill_mentor_user_id,class_id from employee where status='ACTIVE' and batch_id is not null order by id")){
      long employeeId=number(employee.get("id"));Map<String,Object> scheme;
      try{scheme=evaluation.schemeFor(employeeId,month);}catch(BusinessException ignored){continue;}
      // 整场统一截止时间：显式传参优先，其次方案 due_at，最后周期末兜底；过期配置按自动/手动分别处理。
      LocalDateTime due=dueOf(scheme,month,dueAt,automatic,warned);
      if(enabled(scheme,"STATION"))for(var station:evaluation.stationPeriods(employeeId,month)){
        created+=createTask(employeeId,month,"STATION",station.stationId(),due,operator,stationManagerIds(station.stationId()));
      }
      // 技能导师取档案 skill_mentor_user_id，技管老师取档案 mentor_user_id，区域经理按当期在站站点的管辖范围。
      if(enabled(scheme,"SKILL_MENTOR")){List<Long> defaults=new ArrayList<>();addId(defaults,employee.get("skill_mentor_user_id"));created+=createTask(employeeId,month,"SKILL_MENTOR",0,due,operator,defaults);}
      if(enabled(scheme,"TECH_MANAGER")){List<Long> defaults=new ArrayList<>();addId(defaults,employee.get("mentor_user_id"));created+=createTask(employeeId,month,"TECH_MANAGER",0,due,operator,defaults);}
      if(enabled(scheme,"AREA_MANAGER"))created+=createTask(employeeId,month,"AREA_MANAGER",0,due,operator,areaManagerIds(evaluation.stationPeriods(employeeId,month).stream().map(EvaluationService.StationPeriod::stationId).toList()));
      // 班主任评价：员工所在班级绑定的培训管理员（training_admin_class_scope）。
      if(enabled(scheme,"CLASS_TEACHER"))created+=createTask(employeeId,month,"CLASS_TEACHER",0,due,operator,classTeacherIds(employee.get("class_id")));
      // 定性评价：按方案勾选的角色逐个解析，一人多角色只留一条 reviewer（LinkedHashSet 去重）；截止时间与其它维度一致。
      if(enabled(scheme,QUALITATIVE)){
        Set<Long> stations=new LinkedHashSet<>();
        for(var period:evaluation.stationPeriods(employeeId,month))stations.add(period.stationId());
        created+=createTask(employeeId,month,QUALITATIVE,0,due,operator,new ArrayList<>(qualitativeReviewerIds(scheme,employee,stations)));
      }
    }
    for(String component:COMPONENT_ORDER)reapplyScopeRules(month,component,operator);
    return created;
  }

  /** 发布或兜底生成季度评分任务：评分人按导师关系、站点负责人、培训管理员默认指派。 */
  @Transactional
  public int generateQuarter(String key,LocalDateTime dueAt,long operator){return generateQuarter(key,dueAt,operator,false);}

  /** automatic=true：定时/自动发布触发的季度生成，过期 due_at 回落季末月最后一天并写告警。 */
  @Transactional
  public int generateQuarter(String key,LocalDateTime dueAt,long operator,boolean automatic){
    YearMonth start=EvaluationService.quarterStart(key),end=EvaluationService.quarterEnd(key);
    int created=0;Set<String> warned=new HashSet<>();
    for(var employee:db.queryForList("select id,mentor_user_id,skill_mentor_user_id,class_id from employee where status='ACTIVE' and batch_id is not null order by id")){
      long employeeId=number(employee.get("id"));Map<String,Object> scheme;
      try{scheme=evaluation.quarterSchemeFor(employeeId,key);}catch(BusinessException ignored){continue;}
      // 季度方案的 due_at 就是整场截止时刻：显式传参优先，其次方案 due_at，最后季末月末兜底。
      LocalDateTime due=dueOf(scheme,end,dueAt,automatic,warned);
      if(enabled(scheme,"STATION")){
        Set<Long> stations=new LinkedHashSet<>();
        for(YearMonth month=start;!month.isAfter(end);month=month.plusMonths(1))for(var period:evaluation.stationPeriods(employeeId,month))stations.add(period.stationId());
        for(Long stationId:stations){
          created+=createQuarterTask(employeeId,key,"STATION",stationId,due,operator,stationManagerIds(stationId));
        }
      }
      if(enabled(scheme,"SKILL_MENTOR")){List<Long> defaults=new ArrayList<>();addId(defaults,employee.get("skill_mentor_user_id"));created+=createQuarterTask(employeeId,key,"SKILL_MENTOR",0,due,operator,defaults);}
      if(enabled(scheme,"TECH_MANAGER")){List<Long> defaults=new ArrayList<>();addId(defaults,employee.get("mentor_user_id"));created+=createQuarterTask(employeeId,key,"TECH_MANAGER",0,due,operator,defaults);}
      if(enabled(scheme,"AREA_MANAGER")){
        Set<Long> stations=new LinkedHashSet<>();
        for(YearMonth month=start;!month.isAfter(end);month=month.plusMonths(1))for(var period:evaluation.stationPeriods(employeeId,month))stations.add(period.stationId());
        created+=createQuarterTask(employeeId,key,"AREA_MANAGER",0,due,operator,areaManagerIds(stations));
      }
      if(enabled(scheme,"CLASS_TEACHER"))created+=createQuarterTask(employeeId,key,"CLASS_TEACHER",0,due,operator,classTeacherIds(employee.get("class_id")));
      // 定性评价：季度独立打分，站点取整季在站站点集合，截止时间与其它维度一致。
      if(enabled(scheme,QUALITATIVE)){
        Set<Long> qualitativeStations=new LinkedHashSet<>();
        for(YearMonth month=start;!month.isAfter(end);month=month.plusMonths(1))for(var period:evaluation.stationPeriods(employeeId,month))qualitativeStations.add(period.stationId());
        created+=createQuarterTask(employeeId,key,QUALITATIVE,0,due,operator,new ArrayList<>(qualitativeReviewerIds(scheme,employee,qualitativeStations)));
      }
    }
    return created;
  }

  /** 班主任默认评分人：员工所在班级绑定的启用培训管理员（training_admin_class_scope）。 */
  private List<Long> classTeacherIds(Object classId){
    if(classId==null)return List.of();
    return db.queryForList("select u.id from training_admin_class_scope s join sys_user u on u.id=s.user_id where s.class_id=? and u.enabled=true and exists(select 1 from sys_user_role r where r.user_id=u.id and r.role_code='TRAINING_ADMIN') order by u.display_name,u.id",Long.class,((Number)classId).longValue());
  }

  /** 区域经理默认评分人：管辖范围覆盖员工当期在站站点的启用账号。 */
  private List<Long> areaManagerIds(Collection<Long> stations){
    if(stations==null||stations.isEmpty())return List.of();
    String placeholders=String.join(",",Collections.nCopies(stations.size(),"?"));
    return db.queryForList("select u.id from sys_user u where u.enabled=true and exists(select 1 from sys_user_role r where r.user_id=u.id and r.role_code='AREA_MANAGER') and exists(select 1 from area_manager_scope s where s.user_id=u.id and s.station_id in ("+placeholders+")) order by u.display_name,u.id",Long.class,stations.toArray());
  }

  /** 站长默认评分人：站点负责人范围（station_manager_scope）内的启用账号。 */
  private List<Long> stationManagerIds(long stationId){return db.queryForList("select u.id from station_manager_scope s join sys_user u on u.id=s.user_id where s.station_id=? and u.enabled=true and exists(select 1 from sys_user_role r where r.user_id=u.id and r.role_code='STATION_MANAGER') order by u.display_name,u.id",Long.class,stationId);}

  /** 方案快照里勾选的定性推送角色；未配置时返回空集合（等于该维度没有评分人）。 */
  public List<String> qualitativeRoles(Map<String,Object> scheme){
    Object id=scheme==null?null:scheme.get("id");
    if(!(id instanceof Number value))return List.of();
    return db.queryForList("select role_code from score_scheme_qualitative_role where scheme_id=? order by sort_order,role_code",String.class,value.longValue());
  }

  /** 定性推送对象：按勾选角色解析，一人命中多角色只保留一个 reviewer（能力取并集，打分一次）。 */
  private Set<Long> qualitativeReviewerIds(Map<String,Object> scheme,Map<String,Object> employee,Collection<Long> stations){
    Set<Long> ids=new LinkedHashSet<>();
    for(String role:qualitativeRoles(scheme))switch(role){
      case "STATION_MANAGER"->{for(Long stationId:stations)ids.addAll(stationManagerIds(stationId));}
      case "AREA_MANAGER"->ids.addAll(areaManagerIds(stations));
      case "SKILL_MENTOR"->addId(ids,employee.get("skill_mentor_user_id"));
      case "TECH_MANAGER"->addId(ids,employee.get("mentor_user_id"));
      case "TRAINING_ADMIN"->ids.addAll(classTeacherIds(employee.get("class_id")));
      default->{}
    }
    return ids;
  }

  /**
   * 整场统一截止时间：接口显式传入的截止时刻优先；其次方案配置的 due_at（具体年月日时分）；
   * 都没有时按本周期最后一天 23:59:59 兜底。历史方案 due_at 为空，行为与改造前一致。
   * <p>方案 due_at 已经过期时不再静默沿用：自动生成回落到周期末并回调告警，手动生成直接报错。
   */
  static LocalDateTime dueOf(Map<String,Object> scheme,YearMonth month,LocalDateTime explicit){
    return dueOf(scheme,month,explicit,false,ignored->{});
  }

  /** automatic=true 时过期 due_at 回落周期末并把告警明细交给 onExpired；false 时直接拒绝生成。 */
  static LocalDateTime dueOf(Map<String,Object> scheme,YearMonth month,LocalDateTime explicit,boolean automatic,java.util.function.Consumer<Map<String,Object>> onExpired){
    if(explicit!=null)return explicit;
    LocalDateTime fallback=month.atEndOfMonth().atTime(23,59,59);
    LocalDateTime configured=configuredDue(scheme);
    if(configured==null)return fallback;
    if(!configured.isBefore(LocalDateTime.now()))return configured;
    if(!automatic)throw new BusinessException(400,"方案截止时间 "+configured.format(DEADLINE_TEXT)+" 已过期，请先重设整场截止时间后再生成");
    Map<String,Object> detail=new LinkedHashMap<>();
    detail.put("schemeId",scheme==null?null:scheme.get("id"));
    detail.put("schemeName",scheme==null?null:scheme.get("name"));
    detail.put("period",month.toString());
    detail.put("expiredDueAt",configured.format(DEADLINE_TEXT));
    detail.put("fallbackDueAt",fallback.format(DEADLINE_TEXT));
    detail.put("message","方案截止时间 "+configured.format(DEADLINE_TEXT)+" 已过期，自动生成已回落到 "+fallback.format(DEADLINE_TEXT)+"，请尽快重设整场截止时间");
    onExpired.accept(detail);
    return fallback;
  }

  /** 方案上配置的 due_at，统一还原成具体时刻；没有配置时返回 null。 */
  private static LocalDateTime configuredDue(Map<String,Object> scheme){
    Object configured=scheme==null?null:scheme.get("due_at");
    if(configured==null)return null;
    if(configured instanceof java.sql.Timestamp timestamp)return timestamp.toLocalDateTime();
    if(configured instanceof LocalDateTime value)return value;
    if(configured instanceof java.time.LocalDate date)return date.atTime(23,59,59);
    String text=String.valueOf(configured).trim();
    if(text.isEmpty())return null;
    try{return java.sql.Timestamp.valueOf(text).toLocalDateTime();}
    catch(IllegalArgumentException ignored){return LocalDateTime.parse(text.replace(' ','T'));}
  }

  /** 一次生成内按「方案 + 周期」去重，避免同一份过期方案给每个员工都写一条告警。 */
  private LocalDateTime dueOf(Map<String,Object> scheme,YearMonth month,LocalDateTime explicit,boolean automatic,Set<String> warned){
    return dueOf(scheme,month,explicit,automatic,detail->{
      if(warned.add(Objects.toString(detail.get("schemeId"),"-")+"@"+detail.get("period")))recordExpiredDue(detail);
    });
  }

  /** 过期兜底告警：同时写日志与操作日志（action=DUE_AT_EXPIRED_FALLBACK），审计可直接检索。 */
  private void recordExpiredDue(Map<String,Object> detail){
    log.warn("{}（schemeId={} period={}）",detail.get("message"),detail.get("schemeId"),detail.get("period"));
    db.update("insert into operation_log(action,target_type,target_id,detail) values(?,?,?,?)",DUE_AT_EXPIRED_ACTION,"SCORE_SCHEME",
      detail.get("schemeId") instanceof Number id?id.longValue():null,String.valueOf(detail.get("message")));
  }

  public List<Map<String,Object>> overview(YearMonth month){
    List<Map<String,Object>> result=new ArrayList<>();
    for(String component:OVERVIEW_COMPONENTS){
      List<Map<String,Object>> tasks=list(month,component,null,null,null);var item=new LinkedHashMap<String,Object>();
      item.put("component",component);item.put("taskCount",tasks.size());item.put("employeeCount",tasks.stream().map(x->x.get("employee_id")).distinct().count());
      item.put("unassignedCount",tasks.stream().filter(x->"UNASSIGNED".equals(x.get("status"))).count());
      item.put("pendingCount",tasks.stream().filter(x->Set.of("UPCOMING","PENDING","IN_PROGRESS","OVERDUE").contains(String.valueOf(x.get("status")))).count());
      item.put("completedCount",tasks.stream().filter(x->Set.of("COMPLETED","CLOSED").contains(String.valueOf(x.get("status")))).count());
      item.put("coveredTaskCount",tasks.stream().filter(x->number(x.get("reviewerCount"))>0).count());
      // 定性评价第一版不接入评分范围规则（补人走例外清单），因此这两项固定为 0。
      if(MANUAL_COMPONENTS.contains(component)){
        item.put("ruleCount",db.queryForObject("select count(*) from evaluation_reviewer_scope_rule where period_month=? and component_type=? and status='ACTIVE'",Integer.class,month.atDay(1),component));
        item.put("reviewerCount",db.queryForObject("select count(distinct m.reviewer_user_id) from evaluation_reviewer_scope_rule r join evaluation_reviewer_scope_member m on m.rule_id=r.id where r.period_month=? and r.component_type=? and r.status='ACTIVE'",Integer.class,month.atDay(1),component));
      }else{item.put("ruleCount",0);item.put("reviewerCount",0);}
      result.add(item);
    }
    return result;
  }

  public List<Map<String,Object>> list(YearMonth month,String component,String status,Long reviewerId,String keyword){
    return list(month,component,status,reviewerId,keyword,false);
  }

  /**
   * excludeClosed=true 用于「我的评分任务」：方案删除后任务已被级联置为 CLOSED，这类废任务不能再出现在导师待办里。
   * 已发布成绩锁定的任务靠 decorate 的 locked 状态显示「已锁定」，不依赖库里的 CLOSED 状态。
   */
  public List<Map<String,Object>> list(YearMonth month,String component,String status,Long reviewerId,String keyword,boolean excludeClosed){
    StringBuilder sql=new StringBuilder("""
      select t.id,t.employee_id,t.period_month,t.component_type,t.scope_id,t.starts_at,t.schedule_mode,t.schedule_version,t.due_at,t.note,t.status task_status,
        e.employee_no,e.name employee_name,e.class_id,cls.label class_name,
        e.class_position_id,cp.label class_position_name,
        b.name batch_name,bu.name business_unit_name,s.name station_name,scope.name scope_name,
        exists(select 1 from score_summary ss where ss.employee_id=t.employee_id and ss.summary_type='MONTH' and ss.period_key=date_format(t.period_month,'%Y-%m') and ss.status='PUBLISHED') and not exists(select 1 from evaluation_revision_member rm join evaluation_revision_group rg on rg.id=rm.group_id where rm.employee_id=t.employee_id and rm.period_key=date_format(t.period_month,'%Y-%m') and rm.summary_type='MONTH' and rg.status='DRAFT') locked
      from evaluation_rating_task t join employee e on e.id=t.employee_id
      left join talent_batch b on b.id=e.batch_id left join dictionary_item cls on cls.id=e.class_id and cls.type_code='CLASS' left join dictionary_item cp on cp.id=e.class_position_id and cp.type_code='CLASS_POSITION' left join business_unit bu on bu.id=e.business_unit_id left join service_station s on s.id=e.station_id
      left join service_station scope on scope.id=nullif(t.scope_id,0)
      where t.period_month=?
      """);
    List<Object> args=new ArrayList<>();args.add(month.atDay(1));
    if(excludeClosed)sql.append(" and t.status<>'CLOSED'");
    if(component!=null&&!component.isBlank()){String code=component.toUpperCase(Locale.ROOT);requireComponent(code);sql.append(" and t.component_type=?");args.add(code);}
    if(reviewerId!=null){sql.append(" and exists(select 1 from evaluation_rating_reviewer rr where rr.task_id=t.id and rr.reviewer_user_id=? and rr.status='ACTIVE')");args.add(reviewerId);}
    if(keyword!=null&&!keyword.isBlank()){sql.append(" and (e.name like ? or e.employee_no like ? or b.name like ? or bu.name like ? or s.name like ?)");String q="%"+keyword.trim()+"%";args.addAll(List.of(q,q,q,q,q));}
    sql.append(" order by t.due_at is null,t.due_at,b.name,e.employee_no,t.component_type,t.scope_id");
    List<Map<String,Object>> result=new ArrayList<>();
    for(var row:db.queryForList(sql.toString(),args.toArray())){
      var item=decorate(new LinkedHashMap<>(row));
      if(status==null||status.isBlank()||status.equals(item.get("status")))result.add(item);
    }
    return result;
  }

  public Map<String,Object> detail(Long taskId){return decorate(taskRow(taskId));}

  public List<Map<String,Object>> quarterList(String key,String component,String status,Long reviewerId,String keyword){
    return quarterList(key,component,status,reviewerId,keyword,false);
  }

  /** excludeClosed=true 用于「我的评分任务」：已删除方案留下的季度任务不再出现在导师待办里。 */
  public List<Map<String,Object>> quarterList(String key,String component,String status,Long reviewerId,String keyword,boolean excludeClosed){
    StringBuilder sql=new StringBuilder("""
      select t.id,t.employee_id,t.period_key,t.component_type,t.scope_id,t.due_at,t.status task_status,
        e.employee_no,e.name employee_name,e.class_id,cls.label class_name,
        e.class_position_id,cp.label class_position_name,
        b.name batch_name,bu.name business_unit_name,s.name station_name,scope.name scope_name,
        exists(select 1 from score_summary ss where ss.employee_id=t.employee_id and ss.summary_type='QUARTER' and ss.period_key=t.period_key and ss.status='PUBLISHED') locked
      from evaluation_quarter_rating_task t join employee e on e.id=t.employee_id
      left join talent_batch b on b.id=e.batch_id left join dictionary_item cls on cls.id=e.class_id and cls.type_code='CLASS' left join dictionary_item cp on cp.id=e.class_position_id and cp.type_code='CLASS_POSITION' left join business_unit bu on bu.id=e.business_unit_id left join service_station s on s.id=e.station_id
      left join service_station scope on scope.id=nullif(t.scope_id,0)
      where t.period_key=?
      """);
    List<Object> args=new ArrayList<>();args.add(key);
    if(excludeClosed)sql.append(" and t.status<>'CLOSED'");
    if(component!=null&&!component.isBlank()){String code=component.toUpperCase(Locale.ROOT);requireComponent(code);sql.append(" and t.component_type=?");args.add(code);}
    if(reviewerId!=null){sql.append(" and exists(select 1 from evaluation_quarter_rating_reviewer rr where rr.task_id=t.id and rr.reviewer_user_id=? and rr.status='ACTIVE')");args.add(reviewerId);}
    if(keyword!=null&&!keyword.isBlank()){sql.append(" and (e.name like ? or e.employee_no like ? or b.name like ? or bu.name like ? or s.name like ?)");String q="%"+keyword.trim()+"%";args.addAll(List.of(q,q,q,q,q));}
    sql.append(" order by t.due_at is null,t.due_at,b.name,e.employee_no,t.component_type,t.scope_id");
    List<Map<String,Object>> result=new ArrayList<>();
    for(var row:db.queryForList(sql.toString(),args.toArray())){
      var item=decorateQuarter(new LinkedHashMap<>(row));
      if(status==null||status.isBlank()||status.equals(item.get("status")))result.add(item);
    }
    return result;
  }

  public Map<String,Object> quarterDetail(Long taskId){return decorateQuarter(quarterTaskRow(taskId));}

  /** 例外判定：未分配优先；有评分人但全部失效（停用或角色变更）记为冲突。 */
  public static String exceptionState(int reviewerCount,int eligibleReviewerCount){
    if(reviewerCount==0)return UNASSIGNED;
    return eligibleReviewerCount==0?CONFLICT:ASSIGNED;
  }
  /** 例外清单：只返回自动匹配不到评分人（UNASSIGNED）或已匹配评分人失效（CONFLICT）的任务。 */
  public Map<String,Object> exceptions(String period,YearMonth month,String quarter,boolean includeAll){
    boolean isQuarter="QUARTER".equalsIgnoreCase(period);
    List<Map<String,Object>> tasks=isQuarter?quarterList(quarter,null,null,null,null):list(month,null,null,null,null);
    List<Map<String,Object>> items=new ArrayList<>();int unassigned=0,conflict=0,total=0;
    for(var task:tasks){
      if(CLOSED.equals(task.get("status")))continue;
      total++;
      int reviewers=(int)number(task.get("reviewerCount"));
      int eligible=(int)number(task.get("eligibleReviewerCount"));
      String state=exceptionState(reviewers,eligible);
      if(!ASSIGNED.equals(state)){if(UNASSIGNED.equals(state))unassigned++;else conflict++;}
      if(!includeAll&&ASSIGNED.equals(state))continue;
      task.put("period",isQuarter?"QUARTER":"MONTH");task.put("periodKey",isQuarter?quarter:month.toString());task.put("exceptionType",state);
      task.put("exceptionReason",UNASSIGNED.equals(state)?"系统未匹配到评分人":CONFLICT.equals(state)?"评分人已停用或角色已变更":null);
      items.add(task);
    }
    var result=new LinkedHashMap<String,Object>();
    result.put("period",isQuarter?"QUARTER":"MONTH");result.put("periodKey",isQuarter?quarter:month.toString());
    result.put("totalCount",total);result.put("exceptionCount",unassigned+conflict);result.put("unassignedCount",unassigned);result.put("conflictCount",conflict);
    result.put("items",items);return result;
  }

  /** 季度例外任务就地补人/换人，规则与月度一致：REPLACE 覆盖，ADD 追加。 */
  @Transactional
  public void assignQuarter(Collection<Long> taskIds,Collection<Long> requestedReviewerIds,String mode){
    if(taskIds==null||taskIds.isEmpty())throw new BusinessException(400,"请选择评分任务");
    String effectiveMode=mode==null||mode.isBlank()?"REPLACE":mode.toUpperCase(Locale.ROOT);
    if(!Set.of("REPLACE","ADD").contains(effectiveMode))throw new BusinessException(400,"不支持的分配方式");
    LinkedHashSet<Long> reviewers=new LinkedHashSet<>(requestedReviewerIds==null?List.of():requestedReviewerIds);
    long operator=SecurityUtils.current().id();
    for(Long taskId:new LinkedHashSet<>(taskIds)){
      Map<String,Object> task=quarterTaskRow(taskId);if(quarterLocked(task))throw new BusinessException(409,"已发布季度结果的评分任务不能调整");
      String component=String.valueOf(task.get("component_type"));validateReviewers(component,reviewers);
      if("REPLACE".equals(effectiveMode))db.update("update evaluation_quarter_rating_reviewer set status='REMOVED',removed_at=now() where task_id=? and status='ACTIVE'",taskId);
      for(Long reviewerId:reviewers)db.update("insert into evaluation_quarter_rating_reviewer(task_id,reviewer_user_id,status,assigned_by) values(?,?,'ACTIVE',?) on duplicate key update status='ACTIVE',assigned_by=values(assigned_by),assigned_at=now(),removed_at=null",taskId,reviewerId,operator);
      db.update("update evaluation_quarter_rating_task set updated_by=? where id=?",operator,taskId);
      evaluation.refreshQuarterIfPresent(number(task.get("employee_id")),String.valueOf(task.get("period_key")));
    }
  }

  public boolean hasQuarterTask(Long employeeId,String key,String component,long scopeId){
    Integer count=db.queryForObject("select count(*) from evaluation_quarter_rating_task where employee_id=? and period_key=? and component_type=? and scope_id=? and status='ACTIVE'",Integer.class,employeeId,key,component,scopeId);return count!=null&&count>0;
  }

  public boolean isQuarterAssigned(Long employeeId,String key,String component,long scopeId,Long userId){
    Integer count=db.queryForObject("select count(*) from evaluation_quarter_rating_task t join evaluation_quarter_rating_reviewer r on r.task_id=t.id and r.status='ACTIVE' where t.employee_id=? and t.period_key=? and t.component_type=? and t.scope_id=? and t.status='ACTIVE' and r.reviewer_user_id=?",Integer.class,employeeId,key,component,scopeId,userId);return count!=null&&count>0;
  }

  public List<Map<String,Object>> reviewerOptions(String component){
    String code=requireComponent(component.toUpperCase(Locale.ROOT));
    List<String> roles=roleCodesFor(code);
    String rolePlaceholders=String.join(",",Collections.nCopies(roles.size(),"?"));
    List<Object> args=new ArrayList<>(roles);args.addAll(roles);
    return db.queryForList("select u.id,u.username,u.display_name,"
        +"(select r.role_code from sys_user_role r where r.user_id=u.id and r.role_code in ("+rolePlaceholders+") order by r.role_code limit 1) role "
        +"from sys_user u where u.enabled=true and exists(select 1 from sys_user_role r where r.user_id=u.id and r.role_code in ("+rolePlaceholders+")) "
        +"order by u.display_name,u.username,u.id",args.toArray());
  }

  public List<Map<String,Object>> scopeRules(YearMonth month,String component){
    String code=requireComponent(component.toUpperCase(Locale.ROOT));
    List<Map<String,Object>> result=new ArrayList<>();
    for(var row:db.queryForList("select * from evaluation_reviewer_scope_rule where period_month=? and component_type=? and status='ACTIVE' order by case target_type when 'BUSINESS_UNIT' then 1 when 'BATCH' then 2 else 3 end,target_id,id",month.atDay(1),code)){
      var item=new LinkedHashMap<>(row);long ruleId=number(row.get("id"));String type=String.valueOf(row.get("target_type"));long targetId=number(row.get("target_id"));
      item.put("targetName",scopeTargetName(type,targetId));
      var reviewers=db.queryForList("select u.id,u.username,u.display_name from evaluation_reviewer_scope_member m join sys_user u on u.id=m.reviewer_user_id where m.rule_id=? order by u.display_name,u.id",ruleId);
      // 回显本次评分项对应的角色，而不是账号主角色，避免“导师名单里显示管理员”。
      for(var reviewer:reviewers)reviewer.put("role",roleFor(code));
      item.put("reviewers",reviewers);
      item.put("matchedEmployeeCount",matchedCount(month,code,type,targetId,true));item.put("matchedTaskCount",matchedCount(month,code,type,targetId,false));
      result.add(item);
    }
    return result;
  }

  @Transactional
  public Long saveScopeRule(YearMonth month,String component,String targetType,Long requestedTargetId,Collection<Long> requestedReviewerIds,LocalDateTime dueAt,String note){
    String code=requireComponent(component.toUpperCase(Locale.ROOT));String type=requireTargetType(targetType.toUpperCase(Locale.ROOT));
    if(!"ALL".equals(type)&&requestedTargetId==null)throw new BusinessException(400,"请选择批次或板块");
    long targetId="ALL".equals(type)?0:requestedTargetId;
    validateTarget(type,targetId);LinkedHashSet<Long> reviewers=new LinkedHashSet<>(requestedReviewerIds==null?List.of():requestedReviewerIds);if(reviewers.isEmpty())throw new BusinessException(400,"请至少选择一名评分人");validateReviewers(code,reviewers);
    long operator=SecurityUtils.current().id();String normalizedNote=note==null||note.isBlank()?null:note.trim();
    List<Long> existing=db.queryForList("select id from evaluation_reviewer_scope_rule where period_month=? and component_type=? and target_type=? and target_id=?",Long.class,month.atDay(1),code,type,targetId);Long id;
    if(existing.isEmpty()){db.update("insert into evaluation_reviewer_scope_rule(period_month,component_type,target_type,target_id,due_at,note,created_by,updated_by) values(?,?,?,?,?,?,?,?)",month.atDay(1),code,type,targetId,dueAt,normalizedNote,operator,operator);id=db.queryForObject("select last_insert_id()",Long.class);}
    else{id=existing.get(0);db.update("update evaluation_reviewer_scope_rule set due_at=?,note=?,status='ACTIVE',updated_by=? where id=?",dueAt,normalizedNote,operator,id);db.update("delete from evaluation_reviewer_scope_member where rule_id=?",id);}
    for(Long reviewerId:reviewers)db.update("insert into evaluation_reviewer_scope_member(rule_id,reviewer_user_id) values(?,?)",id,reviewerId);
    reapplyScopeRules(month,code,operator);return id;
  }

  @Transactional
  public Map<String,Object> deleteScopeRule(Long id){
    var rows=db.queryForList("select * from evaluation_reviewer_scope_rule where id=?",id);if(rows.isEmpty())throw new BusinessException(404,"评分范围配置不存在");var before=new LinkedHashMap<>(rows.get(0));
    YearMonth month=YearMonth.from(toDate(before.get("period_month")));String component=String.valueOf(before.get("component_type"));db.update("delete from evaluation_reviewer_scope_rule where id=?",id);reapplyScopeRules(month,component,SecurityUtils.current().id());return before;
  }

  @Transactional
  public void assign(Collection<Long> taskIds,Collection<Long> requestedReviewerIds,String mode,LocalDateTime dueAt,String note){
    if(taskIds==null||taskIds.isEmpty())throw new BusinessException(400,"请选择评分任务");
    String effectiveMode=mode==null||mode.isBlank()?"REPLACE":mode.toUpperCase(Locale.ROOT);
    if(!Set.of("REPLACE","ADD").contains(effectiveMode))throw new BusinessException(400,"不支持的分配方式");
    LinkedHashSet<Long> reviewers=new LinkedHashSet<>(requestedReviewerIds==null?List.of():requestedReviewerIds);
    long operator=SecurityUtils.current().id();
    for(Long taskId:new LinkedHashSet<>(taskIds)){
      Map<String,Object> task=taskRow(taskId);if(locked(task))throw new BusinessException(409,"已发布月度结果的评分任务不能调整");
      String component=String.valueOf(task.get("component_type"));validateReviewers(component,reviewers);
      if("REPLACE".equals(effectiveMode))db.update("update evaluation_rating_reviewer set status='REMOVED',removed_at=now() where task_id=? and status='ACTIVE'",taskId);
      for(Long reviewerId:reviewers)db.update("insert into evaluation_rating_reviewer(task_id,reviewer_user_id,status,assigned_by) values(?,?,'ACTIVE',?) on duplicate key update status='ACTIVE',assigned_by=values(assigned_by),assigned_at=now(),removed_at=null",taskId,reviewerId,operator);
      String normalizedNote=note==null||note.isBlank()?null:note.trim();
      db.update("update evaluation_rating_task set due_at=coalesce(?,due_at),note=coalesce(?,note),updated_by=?,status='ACTIVE' where id=?",dueAt,normalizedNote,operator,taskId);
      evaluation.refreshDraftIfPresent(number(task.get("employee_id")),YearMonth.from(toDate(task.get("period_month"))));
    }
  }

  public boolean hasTask(Long employeeId,YearMonth month,String component,long scopeId){
    Integer count=db.queryForObject("select count(*) from evaluation_rating_task where employee_id=? and period_month=? and component_type=? and scope_id=? and status='ACTIVE'",Integer.class,employeeId,month.atDay(1),component,scopeId);return count!=null&&count>0;
  }

  public boolean isAssigned(Long employeeId,YearMonth month,String component,long scopeId,Long userId){
    Integer count=db.queryForObject("select count(*) from evaluation_rating_task t join evaluation_rating_reviewer r on r.task_id=t.id and r.status='ACTIVE' where t.employee_id=? and t.period_month=? and t.component_type=? and t.scope_id=? and t.status='ACTIVE' and r.reviewer_user_id=?",Integer.class,employeeId,month.atDay(1),component,scopeId,userId);return count!=null&&count>0;
  }

  public boolean hasAnyAssignment(Long employeeId,YearMonth month,Long userId){
    Integer count=db.queryForObject("select count(*) from evaluation_rating_task t join evaluation_rating_reviewer r on r.task_id=t.id and r.status='ACTIVE' where t.employee_id=? and t.period_month=? and t.status='ACTIVE' and r.reviewer_user_id=?",Integer.class,employeeId,month.atDay(1),userId);return count!=null&&count>0;
  }

  public boolean hasAnyQuarterAssignment(Long employeeId,String key,Long userId){
    Integer count=db.queryForObject("select count(*) from evaluation_quarter_rating_task t join evaluation_quarter_rating_reviewer r on r.task_id=t.id and r.status='ACTIVE' where t.employee_id=? and t.period_key=? and t.status='ACTIVE' and r.reviewer_user_id=?",Integer.class,employeeId,key,userId);return count!=null&&count>0;
  }

  /**
   * 站长/区域经理的服务站范围被撤销或收窄后，停用其不再负责的未提交评分分配。
   * 已提交的评分保留，避免回头改写历史平均分；无评分人的任务会落到例外清单的 UNASSIGNED，由管理员换人或重开方案。
   */
  @Transactional
  public int releaseStaleReviewers(Collection<Long> userIds){
    int released=0;
    for(Long userId:userIds){
      if(userId==null)continue;
      released+=db.update("""
        update evaluation_rating_reviewer r join evaluation_rating_task t on t.id=r.task_id
        set r.status='REMOVED',r.removed_at=now()
        where r.reviewer_user_id=? and r.status='ACTIVE' and t.status='ACTIVE' and t.component_type='STATION' and t.scope_id>0
          and not exists(select 1 from station_manager_scope s where s.station_id=t.scope_id and s.user_id=r.reviewer_user_id)
          and not exists(select 1 from monthly_evaluation m where m.employee_id=t.employee_id and m.period_month=t.period_month
            and m.evaluator_type='STATION' and m.scope_id=t.scope_id and m.evaluator_user_id=r.reviewer_user_id)
        """,userId);
      released+=db.update("""
        update evaluation_quarter_rating_reviewer r join evaluation_quarter_rating_task t on t.id=r.task_id
        set r.status='REMOVED',r.removed_at=now()
        where r.reviewer_user_id=? and r.status='ACTIVE' and t.status='ACTIVE' and t.component_type='STATION' and t.scope_id>0
          and not exists(select 1 from station_manager_scope s where s.station_id=t.scope_id and s.user_id=r.reviewer_user_id)
          and not exists(select 1 from quarter_evaluation q where q.employee_id=t.employee_id and q.period_key=t.period_key
            and q.evaluator_type='STATION' and q.scope_id=t.scope_id and q.evaluator_user_id=r.reviewer_user_id)
        """,userId);
      // 区域经理覆盖多个站点，只有账号不再负责任何站点时才停用未提交的区域分配。
      released+=db.update("""
        update evaluation_rating_reviewer r join evaluation_rating_task t on t.id=r.task_id
        set r.status='REMOVED',r.removed_at=now()
        where r.reviewer_user_id=? and r.status='ACTIVE' and t.status='ACTIVE' and t.component_type='AREA_MANAGER'
          and not exists(select 1 from area_manager_scope s where s.user_id=r.reviewer_user_id)
          and not exists(select 1 from monthly_evaluation m where m.employee_id=t.employee_id and m.period_month=t.period_month
            and m.evaluator_type='AREA_MANAGER' and m.evaluator_user_id=r.reviewer_user_id)
        """,userId);
      released+=db.update("""
        update evaluation_quarter_rating_reviewer r join evaluation_quarter_rating_task t on t.id=r.task_id
        set r.status='REMOVED',r.removed_at=now()
        where r.reviewer_user_id=? and r.status='ACTIVE' and t.status='ACTIVE' and t.component_type='AREA_MANAGER'
          and not exists(select 1 from area_manager_scope s where s.user_id=r.reviewer_user_id)
          and not exists(select 1 from quarter_evaluation q where q.employee_id=t.employee_id and q.period_key=t.period_key
            and q.evaluator_type='AREA_MANAGER' and q.evaluator_user_id=r.reviewer_user_id)
        """,userId);
    }
    return released;
  }

  private int createTask(long employeeId,YearMonth month,String component,long scopeId,LocalDateTime dueAt,long operator,List<Long> defaults){
    int inserted=db.update("insert ignore into evaluation_rating_task(employee_id,period_month,component_type,scope_id,due_at,created_by,updated_by) values(?,?,?,?,?,?,?)",employeeId,month.atDay(1),component,scopeId,dueAt,operator,operator);
    if(inserted==0)return 0;
    Long taskId=db.queryForObject("select id from evaluation_rating_task where employee_id=? and period_month=? and component_type=? and scope_id=?",Long.class,employeeId,month.atDay(1),component,scopeId);
    for(Long reviewerId:new LinkedHashSet<>(defaults))if(eligibleReviewer(component,reviewerId))
      db.update("insert into evaluation_rating_reviewer(task_id,reviewer_user_id,status,assigned_by) values(?,?,'ACTIVE',?)",taskId,reviewerId,operator);
    return 1;
  }

  private Map<String,Object> taskRow(Long taskId){
    var rows=db.queryForList("""
      select t.*,e.employee_no,e.name employee_name,b.name batch_name,bu.name business_unit_name,s.name station_name,scope.name scope_name,
        exists(select 1 from score_summary ss where ss.employee_id=t.employee_id and ss.summary_type='MONTH' and ss.period_key=date_format(t.period_month,'%Y-%m') and ss.status='PUBLISHED') and not exists(select 1 from evaluation_revision_member rm join evaluation_revision_group rg on rg.id=rm.group_id where rm.employee_id=t.employee_id and rm.period_key=date_format(t.period_month,'%Y-%m') and rm.summary_type='MONTH' and rg.status='DRAFT') locked
      from evaluation_rating_task t join employee e on e.id=t.employee_id
      left join talent_batch b on b.id=e.batch_id left join business_unit bu on bu.id=e.business_unit_id left join service_station s on s.id=e.station_id
      left join service_station scope on scope.id=nullif(t.scope_id,0) where t.id=?
      """,taskId);
    if(rows.isEmpty())throw new BusinessException(404,"评分任务不存在");return new LinkedHashMap<>(rows.get(0));
  }

  private Map<String,Object> decorate(Map<String,Object> task){
    long taskId=number(task.get("id")),employeeId=number(task.get("employee_id")),scopeId=number(task.get("scope_id"));
    String component=String.valueOf(task.get("component_type"));LocalDate month=toDate(task.get("period_month"));
    boolean qualitative=QUALITATIVE.equals(component);
    // 定性评价的分数落在 qualitative_review（按 task_type='MONTH' 区分），其余人工项读 monthly_evaluation；
    // 不分支会出现"已提交却永远显示未提交"。
    List<Map<String,Object>> reviewers=qualitative?db.queryForList("""
      select r.reviewer_user_id reviewerId,u.display_name reviewerName,u.username,r.assigned_at assignedAt,
        r.assignment_source assignmentSource,r.scope_rule_id scopeRuleId,u.enabled reviewerEnabled,
        exists(select 1 from sys_user_role sr where sr.user_id=u.id and sr.role_code in ('STATION_MANAGER','AREA_MANAGER','MENTOR','TRAINING_ADMIN')) reviewerRoleMatch,
        q.total_score score,q.comment,q.submitted_at submittedAt
      from evaluation_rating_reviewer r join sys_user u on u.id=r.reviewer_user_id
      left join qualitative_review q on q.task_type='MONTH' and q.task_id=r.task_id and q.reviewer_user_id=r.reviewer_user_id
      where r.task_id=? and r.status='ACTIVE' order by u.display_name,u.id
      """,taskId):db.queryForList("""
      select r.reviewer_user_id reviewerId,u.display_name reviewerName,u.username,r.assigned_at assignedAt,
        r.assignment_source assignmentSource,r.scope_rule_id scopeRuleId,u.enabled reviewerEnabled,
        exists(select 1 from sys_user_role sr where sr.user_id=u.id and sr.role_code=?) reviewerRoleMatch,
        m.score,m.comment,m.submitted_at submittedAt
      from evaluation_rating_reviewer r join sys_user u on u.id=r.reviewer_user_id
      left join monthly_evaluation m on m.employee_id=? and m.period_month=? and m.evaluator_type=? and m.scope_id=? and m.evaluator_user_id=r.reviewer_user_id
      where r.task_id=? and r.status='ACTIVE' order by u.display_name,u.id
      """,roleFor(component),employeeId,month,component,scopeId,taskId);
    // 回显评分项对应的角色，而不是账号主角色。
    String roleLabel=qualitative?QUALITATIVE:roleFor(component);
    for(var reviewer:reviewers){reviewer.put("role",roleLabel);reviewer.put("eligible",truthy(reviewer.remove("reviewerEnabled"))&&truthy(reviewer.remove("reviewerRoleMatch")));}
    int eligible=(int)reviewers.stream().filter(x->Boolean.TRUE.equals(x.get("eligible"))).count();
    int submitted=(int)reviewers.stream().filter(x->x.get("score")!=null).count();
    List<BigDecimal> scores=reviewers.stream().filter(x->x.get("score")!=null).map(x->new BigDecimal(String.valueOf(x.get("score")))).toList();
    BigDecimal average=EvaluationRules.average(scores);
    boolean complete=!reviewers.isEmpty()&&submitted==reviewers.size();
    var opportunities=db.queryForList("select participant_id,starts_at,ends_at from submission_opportunity where resource_type='EVALUATION' and resource_id=? and status='ACTIVE' and ends_at>now()",taskId);
    Map<String,Object> mine=opportunities.stream().filter(o->((Number)o.get("participant_id")).longValue()==SecurityUtils.current().id()).findFirst().orElse(null);
    task.put("personal_opportunity",mine!=null);task.put("pendingPersonalCount",opportunities.size());
    Object effectiveEnd=mine==null?task.get("due_at"):mine.get("ends_at"),effectiveStart=mine==null?task.get("starts_at"):mine.get("starts_at");
    if(mine!=null){task.put("due_at",effectiveEnd);task.put("starts_at",effectiveStart);}
    if(mine==null&&!opportunities.isEmpty())effectiveEnd=opportunities.stream().map(o->com.talent.platform.schedule.TimeWindow.time(o.get("ends_at"))).max(java.util.Comparator.naturalOrder()).orElse(null);
    boolean upcoming=effectiveStart!=null&&com.talent.platform.schedule.TimeWindow.now().isBefore(com.talent.platform.schedule.TimeWindow.time(effectiveStart));
    String state;if(locked(task)||"CLOSED".equals(task.get("task_status"))||"CLOSED".equals(task.get("status")))state="CLOSED";else if(reviewers.isEmpty())state="UNASSIGNED";else if(complete&&opportunities.isEmpty())state="COMPLETED";else if(upcoming)state="UPCOMING";else if(isOverdue(effectiveEnd))state="OVERDUE";else if(submitted>0)state="IN_PROGRESS";else state="PENDING";
    task.put("reviewers",reviewers);task.put("reviewerCount",reviewers.size());task.put("eligibleReviewerCount",eligible);task.put("submittedCount",submitted);task.put("averageScore",average);task.put("finalAverageScore",qualitative?(submitted>0?average:null):(complete?average:null));task.put("status",state);task.put("locked",locked(task));return task;
  }

  private int createQuarterTask(long employeeId,String key,String component,long scopeId,LocalDateTime dueAt,long operator,List<Long> defaults){
    int inserted=db.update("insert ignore into evaluation_quarter_rating_task(employee_id,period_key,component_type,scope_id,due_at,created_by,updated_by) values(?,?,?,?,?,?,?)",employeeId,key,component,scopeId,dueAt,operator,operator);
    if(inserted==0)return 0;
    Long taskId=db.queryForObject("select id from evaluation_quarter_rating_task where employee_id=? and period_key=? and component_type=? and scope_id=?",Long.class,employeeId,key,component,scopeId);
    for(Long reviewerId:new LinkedHashSet<>(defaults))if(eligibleReviewer(component,reviewerId))
      db.update("insert into evaluation_quarter_rating_reviewer(task_id,reviewer_user_id,status,assigned_by) values(?,?,'ACTIVE',?)",taskId,reviewerId,operator);
    return 1;
  }

  private Map<String,Object> quarterTaskRow(Long taskId){
    var rows=db.queryForList("""
      select t.*,e.employee_no,e.name employee_name,b.name batch_name,bu.name business_unit_name,s.name station_name,scope.name scope_name,
        exists(select 1 from score_summary ss where ss.employee_id=t.employee_id and ss.summary_type='QUARTER' and ss.period_key=t.period_key and ss.status='PUBLISHED') locked
      from evaluation_quarter_rating_task t join employee e on e.id=t.employee_id
      left join talent_batch b on b.id=e.batch_id left join business_unit bu on bu.id=e.business_unit_id left join service_station s on s.id=e.station_id
      left join service_station scope on scope.id=nullif(t.scope_id,0) where t.id=?
      """,taskId);
    if(rows.isEmpty())throw new BusinessException(404,"评分任务不存在");return new LinkedHashMap<>(rows.get(0));
  }

  private Map<String,Object> decorateQuarter(Map<String,Object> task){
    long taskId=number(task.get("id")),employeeId=number(task.get("employee_id")),scopeId=number(task.get("scope_id"));
    String component=String.valueOf(task.get("component_type")),key=String.valueOf(task.get("period_key"));
    boolean qualitative=QUALITATIVE.equals(component);
    List<Map<String,Object>> reviewers=qualitative?db.queryForList("""
      select r.reviewer_user_id reviewerId,u.display_name reviewerName,u.username,r.assigned_at assignedAt,u.enabled reviewerEnabled,
        exists(select 1 from sys_user_role sr where sr.user_id=u.id and sr.role_code in ('STATION_MANAGER','AREA_MANAGER','MENTOR','TRAINING_ADMIN')) reviewerRoleMatch,
        q.total_score score,q.comment,q.submitted_at submittedAt
      from evaluation_quarter_rating_reviewer r join sys_user u on u.id=r.reviewer_user_id
      left join qualitative_review q on q.task_type='QUARTER' and q.task_id=r.task_id and q.reviewer_user_id=r.reviewer_user_id
      where r.task_id=? and r.status='ACTIVE' order by u.display_name,u.id
      """,taskId):db.queryForList("""
      select r.reviewer_user_id reviewerId,u.display_name reviewerName,u.username,r.assigned_at assignedAt,u.enabled reviewerEnabled,
        exists(select 1 from sys_user_role sr where sr.user_id=u.id and sr.role_code=?) reviewerRoleMatch,
        q.score,q.comment,q.submitted_at submittedAt
      from evaluation_quarter_rating_reviewer r join sys_user u on u.id=r.reviewer_user_id
      left join quarter_evaluation q on q.employee_id=? and q.period_key=? and q.evaluator_type=? and q.scope_id=? and q.evaluator_user_id=r.reviewer_user_id
      where r.task_id=? and r.status='ACTIVE' order by u.display_name,u.id
      """,roleFor(component),employeeId,key,component,scopeId,taskId);
    String roleLabel=qualitative?QUALITATIVE:roleFor(component);
    for(var reviewer:reviewers){reviewer.put("role",roleLabel);reviewer.put("eligible",truthy(reviewer.remove("reviewerEnabled"))&&truthy(reviewer.remove("reviewerRoleMatch")));}
    int eligible=(int)reviewers.stream().filter(x->Boolean.TRUE.equals(x.get("eligible"))).count();
    int submitted=(int)reviewers.stream().filter(x->x.get("score")!=null).count();
    List<BigDecimal> scores=reviewers.stream().filter(x->x.get("score")!=null).map(x->new BigDecimal(String.valueOf(x.get("score")))).toList();
    BigDecimal average=EvaluationRules.average(scores);
    boolean complete=!reviewers.isEmpty()&&submitted==reviewers.size();
    String state;if(quarterLocked(task)||"CLOSED".equals(task.get("task_status")))state="CLOSED";else if(reviewers.isEmpty())state="UNASSIGNED";else if(complete)state="COMPLETED";else if(isOverdue(task.get("due_at")))state="OVERDUE";else if(submitted>0)state="IN_PROGRESS";else state="PENDING";
    task.put("reviewers",reviewers);task.put("reviewerCount",reviewers.size());task.put("eligibleReviewerCount",eligible);task.put("submittedCount",submitted);task.put("averageScore",average);task.put("finalAverageScore",qualitative?(submitted>0?average:null):(complete?average:null));task.put("status",state);task.put("locked",quarterLocked(task));return task;
  }

  private void reapplyScopeRules(YearMonth month,String component,long operator){
    List<Map<String,Object>> rules=loadScopeRules(month,component);
    List<Map<String,Object>> tasks=db.queryForList("""
      select t.id,t.employee_id,t.due_at,t.note,e.batch_id,e.business_unit_id,
        exists(select 1 from score_summary s where s.employee_id=t.employee_id and s.summary_type='MONTH' and s.period_key=date_format(t.period_month,'%Y-%m') and s.status='PUBLISHED') locked
      from evaluation_rating_task t join employee e on e.id=t.employee_id
      where t.period_month=? and t.component_type=? and t.status='ACTIVE'
      """,month.atDay(1),component);
    if(rules.isEmpty()){
      db.update("update evaluation_rating_reviewer r join evaluation_rating_task t on t.id=r.task_id set r.status='REMOVED',r.removed_at=now() where t.period_month=? and t.component_type=? and r.status='ACTIVE' and r.assignment_source='SCOPE_RULE'",month.atDay(1),component);return;
    }
    for(var task:tasks){if(locked(task))continue;long taskId=number(task.get("id"));Map<String,Object> rule=bestRule(rules,numberNullable(task.get("batch_id")),numberNullable(task.get("business_unit_id")));
      db.update("update evaluation_rating_reviewer set status='REMOVED',removed_at=now() where task_id=? and status='ACTIVE'",taskId);
      if(rule==null)continue;long ruleId=number(rule.get("id"));
      for(Long reviewerId:db.queryForList("select reviewer_user_id from evaluation_reviewer_scope_member where rule_id=?",Long.class,ruleId))
        db.update("insert into evaluation_rating_reviewer(task_id,reviewer_user_id,status,assigned_by,assignment_source,scope_rule_id) values(?,?,'ACTIVE',?,'SCOPE_RULE',?) on duplicate key update status='ACTIVE',assigned_by=values(assigned_by),assignment_source='SCOPE_RULE',scope_rule_id=values(scope_rule_id),assigned_at=now(),removed_at=null",taskId,reviewerId,operator,ruleId);
      db.update("update evaluation_rating_task set due_at=coalesce(?,due_at),note=coalesce(?,note),updated_by=? where id=?",rule.get("due_at"),rule.get("note"),operator,taskId);
      evaluation.refreshDraftIfPresent(number(task.get("employee_id")),month);
    }
  }

  private List<Map<String,Object>> loadScopeRules(YearMonth month,String component){return db.queryForList("select * from evaluation_reviewer_scope_rule where period_month=? and component_type=? and status='ACTIVE' order by case target_type when 'BUSINESS_UNIT' then 3 when 'BATCH' then 2 else 1 end desc,id",month.atDay(1),component);}
  private Map<String,Object> bestRule(List<Map<String,Object>> rules,Long batchId,Long businessUnitId){for(var rule:rules)if(scopeMatches(String.valueOf(rule.get("target_type")),number(rule.get("target_id")),batchId,businessUnitId))return rule;return null;}
  static boolean scopeMatches(String type,long targetId,Long batchId,Long businessUnitId){return switch(type){case "ALL"->true;case "BATCH"->Objects.equals(batchId,targetId);case "BUSINESS_UNIT"->Objects.equals(businessUnitId,targetId);default->false;};}

  private int matchedCount(YearMonth month,String component,String type,long targetId,boolean employees){
    String filter=switch(type){case "ALL"->"";case "BATCH"->" and e.batch_id=?";case "BUSINESS_UNIT"->" and e.business_unit_id=?";default->throw new BusinessException(400,"不支持的适用范围");};
    List<Object> args=new ArrayList<>();args.add(month.atDay(1));args.add(component);if(!"ALL".equals(type))args.add(targetId);
    String aggregation=employees?"count(distinct t.employee_id)":"count(*)";
    String sql="select "+aggregation+" from evaluation_rating_task t join employee e on e.id=t.employee_id where t.period_month=? and t.component_type=? and t.status='ACTIVE'"+filter;
    Integer count=db.queryForObject(sql,Integer.class,args.toArray());return count==null?0:count;
  }

  private String scopeTargetName(String type,long targetId){return switch(type){case "ALL"->"全员";case "BATCH"->Objects.toString(db.queryForObject("select name from talent_batch where id=?",String.class,targetId),"批次");case "BUSINESS_UNIT"->Objects.toString(db.queryForObject("select name from business_unit where id=?",String.class,targetId),"板块");default->"未知范围";};}
  private void validateTarget(String type,long targetId){if("ALL".equals(type))return;String table="BATCH".equals(type)?"talent_batch":"business_unit";Integer count=db.queryForObject("select count(*) from "+table+" where id=? and enabled=true",Integer.class,targetId);if(count==null||count==0)throw new BusinessException(400,"所选批次或板块不存在或已停用");}
  private String requireTargetType(String type){if(!TARGET_TYPES.contains(type))throw new BusinessException(400,"不支持的适用范围");return type;}

  private void validateReviewers(String component,Set<Long> reviewerIds){
    if(reviewerIds.isEmpty())return;List<String> roles=roleCodesFor(component);
    String placeholders=String.join(",",Collections.nCopies(reviewerIds.size(),"?"));
    String rolePlaceholders=String.join(",",Collections.nCopies(roles.size(),"?"));
    List<Object> args=new ArrayList<>(reviewerIds);args.addAll(roles);
    Integer count=db.queryForObject("select count(*) from sys_user u where u.id in ("+placeholders+") and u.enabled=true and exists(select 1 from sys_user_role r where r.user_id=u.id and r.role_code in ("+rolePlaceholders+"))",Integer.class,args.toArray());
    if(count==null||count!=reviewerIds.size())throw new BusinessException(400,QUALITATIVE.equals(component)?"评分人账号不存在、已停用或不属于定性评价的五类推送角色":"评分人账号不存在、已停用或角色与评分项不匹配");
  }

  private boolean eligibleReviewer(String component,Long reviewerId){
    List<String> roles=roleCodesFor(component);
    String rolePlaceholders=String.join(",",Collections.nCopies(roles.size(),"?"));
    List<Object> args=new ArrayList<>();args.add(reviewerId);args.addAll(roles);
    Integer count=db.queryForObject("select count(*) from sys_user u where u.id=? and u.enabled=true and exists(select 1 from sys_user_role r where r.user_id=u.id and r.role_code in ("+rolePlaceholders+"))",Integer.class,args.toArray());
    return count!=null&&count>0;
  }

  private String requireComponent(String component){if(!MANUAL_COMPONENTS.contains(component)&&!QUALITATIVE.equals(component))throw new BusinessException(400,"仅人工评分项需要分配评分人");return component;}
  /** 定性评价一个评分项对应五类推送角色（集合），其余人工项仍是一维一角色。 */
  private List<String> roleCodesFor(String component){return QUALITATIVE.equals(component)?QUALITATIVE_ROLES:List.of(roleFor(component));}
  private String roleFor(String component){return switch(component){case "SKILL_MENTOR","TECH_MANAGER"->"MENTOR";case "STATION"->"STATION_MANAGER";case "AREA_MANAGER"->"AREA_MANAGER";case "CLASS_TEACHER"->"TRAINING_ADMIN";default->throw new BusinessException(400,"不支持的评分项");};}
  private boolean enabled(Map<String,Object> scheme,String component){Object value=scheme.get(component.toLowerCase(Locale.ROOT)+"_enabled");return Boolean.TRUE.equals(value)||value instanceof Number n&&n.intValue()!=0;}
  private boolean locked(Map<String,Object> task){Object value=task.get("locked");return truthy(value);}
  private boolean quarterLocked(Map<String,Object> task){return truthy(task.get("locked"));}
  private boolean truthy(Object value){return Boolean.TRUE.equals(value)||value instanceof Number n&&n.intValue()!=0;}
  private boolean isOverdue(Object value){return value!=null&&toDateTime(value).isBefore(LocalDateTime.now());}
  private LocalDate toDate(Object value){if(value instanceof LocalDate d)return d;if(value instanceof java.sql.Date d)return d.toLocalDate();if(value instanceof Timestamp t)return t.toLocalDateTime().toLocalDate();return LocalDate.parse(String.valueOf(value).substring(0,10));}
  private LocalDateTime toDateTime(Object value){if(value instanceof LocalDateTime d)return d;if(value instanceof Timestamp t)return t.toLocalDateTime();return LocalDateTime.parse(String.valueOf(value).replace(' ','T')) ;}
  private long number(Object value){return ((Number)value).longValue();}
  private Long numberNullable(Object value){return value==null?null:((Number)value).longValue();}
  private void addId(Collection<Long> values,Object value){if(value!=null)values.add(number(value));}
}
