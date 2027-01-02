package com.talent.platform.evaluation;

import com.talent.platform.common.BusinessException;
import com.talent.platform.security.SecurityUtils;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.*;

/**
 * 已发布方案的「补推缺失评分人」。
 *
 * <p>生成评分任务时，站长/区域经理按员工当期在站站点解析；新入职员工整期没有在站记录时，
 * 定性任务会漏推整类角色。本服务按方案里配置的定性推送角色逐一核对现有任务，
 * 只补充「按当前档案本该推送、库里却没有」的评分人：站长/区域经理取员工当前 station_id，
 * 技能导师取 skill_mentor_user_id，技管导师取 mentor_user_id，培训管理员取当前班级绑定的培训管理员；
 * 不做任何月份/季度/onboard_date 校验。
 *
 * <p>写入只新增：已存在评分人的任务（不论 ACTIVE 还是历史 REMOVED 记录）一律跳过，
 * 不删除、不改状态、不动已提交评分与任务状态。
 */
@Service
public class EvaluationReviewerBackfillService {
  public static final String STATION_MANAGER="STATION_MANAGER",AREA_MANAGER="AREA_MANAGER",SKILL_MENTOR="SKILL_MENTOR",TECH_MANAGER="TECH_MANAGER",TRAINING_ADMIN="TRAINING_ADMIN";
  private static final Map<String,String> ROLE_LABELS;
  static{
    Map<String,String> labels=new LinkedHashMap<>();
    labels.put(STATION_MANAGER,"站长");labels.put(AREA_MANAGER,"区域经理");labels.put(SKILL_MENTOR,"技能导师");labels.put(TECH_MANAGER,"技管导师");labels.put(TRAINING_ADMIN,"培训管理员");
    ROLE_LABELS=Collections.unmodifiableMap(labels);
  }
  private final JdbcTemplate db;

  public EvaluationReviewerBackfillService(JdbcTemplate db){this.db=db;}

  /** dry-run：只计算不落库，返回按角色分组的新增名单与跳过数量。 */
  public Map<String,Object> preview(Long schemeId){return plan(scheme(schemeId),false);}

  /** 执行补推：只插入缺失的评分人，返回实际新增与跳过数量（重复执行第二次新增 0）。 */
  @Transactional
  public Map<String,Object> execute(Long schemeId){return plan(scheme(schemeId),true);}

  private Map<String,Object> plan(Map<String,Object> scheme,boolean write){
    long schemeId=number(scheme.get("id"));
    List<String> roles=roles(schemeId);
    if(roles.isEmpty())throw new BusinessException(400,"该方案未配置定性推送角色，无需补推");
    boolean quarter=quarter(scheme);
    String periodKey=periodKey(scheme);
    String taskTable=quarter?"evaluation_quarter_rating_task":"evaluation_rating_task";
    String reviewerTable=quarter?"evaluation_quarter_rating_reviewer":"evaluation_rating_reviewer";
    List<Map<String,Object>> tasks=tasks(scheme,taskTable,quarter,periodKey);
    Map<Long,Set<Long>> existing=existingReviewers(scheme,taskTable,reviewerTable,quarter,periodKey);
    Map<String,RoleStat> stats=new LinkedHashMap<>();
    roles.forEach(role->stats.put(role,new RoleStat(role)));
    List<Pending> pending=new ArrayList<>();
    int skipped=0;
    for(var task:tasks){
      long taskId=number(task.get("id"));
      Set<Long> have=existing.getOrDefault(taskId,Set.of()),seen=new LinkedHashSet<>();
      for(String role:roles){
        for(var reviewer:reviewers(role,task).entrySet()){
          long reviewerId=reviewer.getKey();
          // 同一个人命中多个角色只补一条（与生成时 LinkedHashSet 去重口径一致），归到第一个命中的角色上计数。
          if(!seen.add(reviewerId))continue;
          if(have.contains(reviewerId)){skipped++;stats.get(role).skipped++;continue;}
          stats.get(role).added++;
          pending.add(new Pending(taskId,reviewerId,reviewer.getValue(),role,number(task.get("employee_id")),
            Objects.toString(task.get("employee_no"),null),Objects.toString(task.get("employee_name"),null),Objects.toString(task.get("station_name"),null)));
        }
      }
    }
    List<Pending> applied=new ArrayList<>();
    if(write){
      long operator=SecurityUtils.current().id();
      for(Pending item:pending){
        // insert ignore + 只插入不更新：并发下已被别人补上的按跳过错开，不会覆盖已有记录。
        if(db.update("insert ignore into "+reviewerTable+"(task_id,reviewer_user_id,status,assigned_by) values(?,?,'ACTIVE',?)",item.taskId(),item.reviewerId(),operator)>0)applied.add(item);
        else{stats.get(item.role()).added--;stats.get(item.role()).skipped++;skipped++;}
      }
    }else applied.addAll(pending);
    Map<String,Map<Long,String>> roleReviewers=new LinkedHashMap<>();
    Map<Long,List<Pending>> byTask=new LinkedHashMap<>();
    for(Pending item:applied){
      roleReviewers.computeIfAbsent(item.role(),ignored->new LinkedHashMap<>()).put(item.reviewerId(),item.reviewerName());
      byTask.computeIfAbsent(item.taskId(),ignored->new ArrayList<>()).add(item);
    }
    var result=new LinkedHashMap<String,Object>();
    result.put("schemeId",schemeId);result.put("schemeName",scheme.get("name"));
    result.put("periodType",quarter?"QUARTER":"MONTH");result.put("periodKey",periodKey);
    result.put("batchId",scheme.get("batch_id"));result.put("businessUnitId",scheme.get("business_unit_id"));
    result.put("businessUnitName",scheme.get("business_unit_name"));
    result.put("dryRun",!write);result.put("taskCount",tasks.size());
    result.put("missingTaskCount",byTask.size());result.put("addedCount",applied.size());
    result.put("skippedCount",skipped);result.put("reviewerCount",roleReviewers.values().stream().mapToInt(Map::size).sum());
    List<Map<String,Object>> roleItems=new ArrayList<>();
    for(RoleStat stat:stats.values()){
      Map<Long,String> reviewers=roleReviewers.getOrDefault(stat.role,Map.of());var item=new LinkedHashMap<String,Object>();
      item.put("role",stat.role);item.put("roleLabel",ROLE_LABELS.get(stat.role));
      item.put("addedCount",stat.added);item.put("skippedCount",stat.skipped);item.put("reviewerCount",reviewers.size());
      item.put("reviewers",reviewers.entrySet().stream().map(x->reviewerItem(x.getKey(),x.getValue())).toList());
      roleItems.add(item);
    }
    result.put("roles",roleItems);
    List<Map<String,Object>> taskItems=new ArrayList<>();
    for(var entry:byTask.entrySet()){
      Pending first=entry.getValue().get(0);var item=new LinkedHashMap<String,Object>();
      item.put("taskId",entry.getKey());item.put("employeeId",first.employeeId());item.put("employeeNo",first.employeeNo());
      item.put("employeeName",first.employeeName());item.put("stationName",first.stationName());
      item.put("addReviewers",entry.getValue().stream().map(x->{var row=reviewerItem(x.reviewerId(),x.reviewerName());row.put("role",x.role());row.put("roleLabel",ROLE_LABELS.get(x.role()));return row;}).toList());
      taskItems.add(item);
    }
    result.put("tasks",taskItems);
    return result;
  }

  private Map<String,Object> scheme(long schemeId){
    var rows=db.queryForList("select s.*,bu.name business_unit_name from score_scheme s left join business_unit bu on bu.id=s.business_unit_id where s.id=? and s.status<>'DELETED'",schemeId);
    if(rows.isEmpty())throw new BusinessException(404,"评分方案不存在");
    Map<String,Object> scheme=rows.get(0);
    if(!"PUBLISHED".equals(String.valueOf(scheme.get("status"))))throw new BusinessException(400,"仅已发布方案支持补推缺失评分人");
    return scheme;
  }

  private static boolean quarter(Map<String,Object> scheme){return "QUARTER".equals(String.valueOf(scheme.get("period_type")));}

  /** 方案对应的周期键：月度 yyyy-MM，季度 yyyy-Qn（老方案没有 effective_quarter 时按生效月推算）。 */
  private static String periodKey(Map<String,Object> scheme){
    LocalDate month=date(scheme.get("effective_month"));
    if(!quarter(scheme))return YearMonth.from(month).toString();
    Object key=scheme.get("effective_quarter");
    return key==null||String.valueOf(key).isBlank()?EvaluationService.quarterKey(YearMonth.from(month)):String.valueOf(key).trim();
  }

  private List<String> roles(long schemeId){
    return db.queryForList("select role_code from score_scheme_qualitative_role where scheme_id=? order by sort_order,role_code",String.class,schemeId)
      .stream().filter(ROLE_LABELS::containsKey).toList();
  }

  private List<Map<String,Object>> tasks(Map<String,Object> scheme,String taskTable,boolean quarter,String periodKey){
    StringBuilder sql=new StringBuilder("select t.id,t.employee_id,e.employee_no,e.name employee_name,e.station_id,e.mentor_user_id,e.skill_mentor_user_id,e.class_id,s.name station_name from "+taskTable+" t join employee e on e.id=t.employee_id left join service_station s on s.id=e.station_id where t.component_type='QUALITATIVE' and t.status='ACTIVE' and t."+(quarter?"period_key":"period_month")+"=?");
    List<Object> args=new ArrayList<>();args.add(quarter?periodKey:date(scheme.get("effective_month")));
    appendScope(sql,args,scheme);sql.append(" order by e.employee_no,t.id");
    return db.queryForList(sql.toString(),args.toArray());
  }

  /** 已有评分人：任何状态的存在性都算“已有”，保证只新增、绝不复用或改动历史记录。 */
  private Map<Long,Set<Long>> existingReviewers(Map<String,Object> scheme,String taskTable,String reviewerTable,boolean quarter,String periodKey){
    StringBuilder sql=new StringBuilder("select r.task_id,r.reviewer_user_id from "+reviewerTable+" r join "+taskTable+" t on t.id=r.task_id join employee e on e.id=t.employee_id where t.component_type='QUALITATIVE' and t.status='ACTIVE' and t."+(quarter?"period_key":"period_month")+"=?");
    List<Object> args=new ArrayList<>();args.add(quarter?periodKey:date(scheme.get("effective_month")));
    appendScope(sql,args,scheme);
    Map<Long,Set<Long>> result=new LinkedHashMap<>();
    for(var row:db.queryForList(sql.toString(),args.toArray()))result.computeIfAbsent(number(row.get("task_id")),ignored->new LinkedHashSet<>()).add(number(row.get("reviewer_user_id")));
    return result;
  }

  /** 方案范围：同批次 + 同板块（板块为空=不限板块），避免误伤其它板块方案的任务。 */
  private void appendScope(StringBuilder sql,List<Object> args,Map<String,Object> scheme){
    Object batch=scheme.get("batch_id");if(batch!=null){sql.append(" and e.batch_id=?");args.add(number(batch));}
    Object unit=scheme.get("business_unit_id");if(unit!=null){sql.append(" and e.business_unit_id=?");args.add(number(unit));}
  }

  /** 按角色取“当前情况”下本该推送的评分人，顺序与方案里的角色顺序一致。 */
  private Map<Long,String> reviewers(String role,Map<String,Object> employee){
    return switch(role){
      case STATION_MANAGER->scopeReviewers("station_manager_scope","station_id",STATION_MANAGER,employee.get("station_id"));
      case AREA_MANAGER->scopeReviewers("area_manager_scope","station_id",AREA_MANAGER,employee.get("station_id"));
      case TRAINING_ADMIN->scopeReviewers("training_admin_class_scope","class_id",TRAINING_ADMIN,employee.get("class_id"));
      case SKILL_MENTOR->personReviewer(employee.get("skill_mentor_user_id"),"技能导师");
      case TECH_MANAGER->personReviewer(employee.get("mentor_user_id"),"技管导师");
      default->Map.of();
    };
  }

  private Map<Long,String> scopeReviewers(String table,String scopeColumn,String role,Object scopeId){
    Map<Long,String> result=new LinkedHashMap<>();
    if(scopeId==null)return result;
    for(var row:db.queryForList("select distinct u.id,u.display_name from "+table+" s join sys_user u on u.id=s.user_id where s."+scopeColumn+"=? and u.enabled=true and exists(select 1 from sys_user_role r where r.user_id=u.id and r.role_code=?) order by u.display_name,u.id",number(scopeId),role))
      result.put(number(row.get("id")),Objects.toString(row.get("display_name"),ROLE_LABELS.get(role)));
    return result;
  }

  /** 单人角色（技能导师/技管导师）：取档案字段，仍要求启用且具备定性可评分角色。 */
  private Map<Long,String> personReviewer(Object userId,String label){
    Map<Long,String> result=new LinkedHashMap<>();
    if(userId==null)return result;
    long id=number(userId);
    var rows=db.queryForList("select u.id,u.display_name from sys_user u where u.id=? and u.enabled=true and exists(select 1 from sys_user_role r where r.user_id=u.id and r.role_code in ('STATION_MANAGER','AREA_MANAGER','MENTOR','TRAINING_ADMIN'))",id);
    if(!rows.isEmpty())result.put(id,Objects.toString(rows.get(0).get("display_name"),label));
    return result;
  }

  private static Map<String,Object> reviewerItem(long id,String name){var item=new LinkedHashMap<String,Object>();item.put("reviewerId",id);item.put("displayName",name);return item;}

  private static LocalDate date(Object value){
    if(value instanceof LocalDate date)return date;
    if(value instanceof java.sql.Date date)return date.toLocalDate();
    if(value instanceof java.time.LocalDateTime date)return date.toLocalDate();
    if(value instanceof java.sql.Timestamp timestamp)return timestamp.toLocalDateTime().toLocalDate();
    return LocalDate.parse(String.valueOf(value).substring(0,10));
  }
  private static long number(Object value){return ((Number)value).longValue();}

  private record Pending(long taskId,long reviewerId,String reviewerName,String role,long employeeId,String employeeNo,String employeeName,String stationName){}
  private static final class RoleStat{private final String role;private int added;private int skipped;private RoleStat(String role){this.role=role;}}
}
