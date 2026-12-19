package com.talent.platform.evaluation;

import com.talent.platform.common.ApiResponse;
import com.talent.platform.common.BusinessException;
import com.talent.platform.security.AuditService;
import com.talent.platform.security.PermissionService;
import com.talent.platform.security.Permissions;
import com.talent.platform.security.SecurityUtils;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.*;

@RestController
@RequestMapping("/api/v1/evaluation")
public class AdjustmentController {
  private final JdbcTemplate db;
  private final PermissionService permissions;
  private final AdjustmentService service;
  private final AuditService audit;
  public AdjustmentController(JdbcTemplate db,PermissionService permissions,AdjustmentService service,AuditService audit){this.db=db;this.permissions=permissions;this.service=service;this.audit=audit;}

  public record CategoryRequest(@Pattern(regexp="BONUS|DEDUCTION") String adjustType,@NotBlank @Size(max=64) String name,@Size(max=500) String description,
    @DecimalMin("0") @Digits(integer=5,fraction=2) BigDecimal suggestedPoints,@DecimalMin("0") @Digits(integer=5,fraction=2) BigDecimal maxPoints,
    Boolean enabled,@Min(0) @Max(999) Integer sortOrder){}
  public record ScopeRequest(boolean all,List<@NotNull Long> batchIds,List<@NotNull Long> businessUnitIds,List<@NotNull Long> classIds,List<@NotNull Long> employeeIds){}
  public record TaskRequest(@NotBlank @Size(max=128) String title,@Pattern(regexp="BONUS|DEDUCTION") String adjustType,@Pattern(regexp="MONTH|QUARTER") String periodType,
    @NotBlank @Size(max=10) String periodKey,@NotNull Long batchId,LocalDateTime deadline,@Min(1) @Max(9) Integer maxClaimsPerEmployee,@Size(max=1000) String note,
    @NotEmpty List<@NotNull Long> categoryIds,@NotNull @Valid ScopeRequest scope,@NotNull @Min(0) Integer version){}
  public record ReviewRequest(@Pattern(regexp="APPROVE|REJECT") String action,@DecimalMin("0") @Digits(integer=5,fraction=2) BigDecimal awardedPoints,@Size(max=1000) String comment){}
  public record AdminEntryRequest(@NotEmpty List<@NotNull Long> employeeIds,@NotNull Long categoryId,@NotBlank @Size(max=2000) String content,
    @NotNull @DecimalMin(value="0",inclusive=false) @Digits(integer=5,fraction=2) BigDecimal points){}
  public record SubmitRequest(@NotNull Long taskId,@NotNull Long categoryId,@NotBlank @Size(max=2000) String content,Long evidenceFileId){}
  public record RevokeRequest(@NotBlank @Size(max=1000) String reason){}
  public record VersionRequest(@NotNull @Min(0) Integer version){}

  private void manage(){permissions.require(Permissions.EVALUATION_MANAGE);}
  private void requireAdmin(){if(!List.of("ADMIN","SUPER_ADMIN").contains(SecurityUtils.current().role()))throw new BusinessException(403,"仅管理员可执行此操作");}
  private long myEmployee(){Long id=db.queryForObject("select id from employee where user_id=?",Long.class,SecurityUtils.current().id());if(id==null)throw new BusinessException(403,"当前账号未绑定员工档案");return id;}
  private AdjustmentService.Scope toScope(ScopeRequest value){
    if(value==null)return AdjustmentService.Scope.manual(List.of());
    return new AdjustmentService.Scope(value.all(),safe(value.batchIds()),safe(value.businessUnitIds()),safe(value.classIds()),safe(value.employeeIds()));
  }
  private List<Long> safe(List<Long> value){return value==null?List.of():value;}

  @GetMapping("/adjustment-categories")
  public ApiResponse<List<Map<String,Object>>> categories(@RequestParam(required=false)String type){
    manage();var args=new ArrayList<Object>();String sql="select * from evaluation_adjustment_category where 1=1";
    if(type!=null&&!type.isBlank()){sql+=" and adjust_type=?";args.add(type);}
    return ApiResponse.ok(db.queryForList(sql+" order by adjust_type,sort_order,id",args.toArray()));
  }

  @PostMapping("/adjustment-categories")
  @Transactional
  public ApiResponse<Long> createCategory(@Valid @RequestBody CategoryRequest q){
    manage();Long operator=SecurityUtils.current().id();
    db.update("insert into evaluation_adjustment_category(adjust_type,name,description,suggested_points,max_points,enabled,sort_order,created_by,updated_by) values(?,?,?,?,?,?,?,?,?)",
      q.adjustType(),q.name().trim(),q.description(),q.suggestedPoints(),q.maxPoints(),q.enabled()==null||q.enabled(),q.sortOrder()==null?0:q.sortOrder(),operator,operator);
    Long id=db.queryForObject("select last_insert_id()",Long.class);audit.log("CREATE_ADJUSTMENT_CATEGORY","ADJUSTMENT_CATEGORY",id,null,q);return ApiResponse.ok(id);
  }

  @PutMapping("/adjustment-categories/{id}")
  @Transactional
  public ApiResponse<Void> updateCategory(@PathVariable Long id,@Valid @RequestBody CategoryRequest q){
    manage();var before=db.queryForList("select * from evaluation_adjustment_category where id=?",id);
    if(before.isEmpty())throw new BusinessException(404,"类别不存在");
    if(!Objects.equals(before.get(0).get("adjust_type"),q.adjustType())&&db.queryForObject("select count(*) from adjustment_task_category where category_id=?",Integer.class,id)>0)throw new BusinessException(409,"类别已被任务引用，不能修改加减分类型");
    db.update("update evaluation_adjustment_category set adjust_type=?,name=?,description=?,suggested_points=?,max_points=?,enabled=?,sort_order=?,updated_by=? where id=?",
      q.adjustType(),q.name().trim(),q.description(),q.suggestedPoints(),q.maxPoints(),q.enabled()==null||q.enabled(),q.sortOrder()==null?0:q.sortOrder(),SecurityUtils.current().id(),id);
    audit.log("UPDATE_ADJUSTMENT_CATEGORY","ADJUSTMENT_CATEGORY",id,before.get(0),q);return ApiResponse.ok(null);
  }

  @DeleteMapping("/adjustment-categories/{id}")
  @Transactional
  public ApiResponse<Void> deleteCategory(@PathVariable Long id){
    manage();var before=db.queryForList("select * from evaluation_adjustment_category where id=?",id);
    if(before.isEmpty())throw new BusinessException(404,"类别不存在");
    if(db.queryForObject("select count(*) from adjustment_task_category where category_id=?",Integer.class,id)>0)throw new BusinessException(409,"类别已被任务引用，请改为停用");
    if(db.queryForObject("select count(*) from adjustment_claim where category_id=?",Integer.class,id)>0)throw new BusinessException(409,"类别已有申报记录，请改为停用");
    db.update("delete from evaluation_adjustment_category where id=?",id);
    audit.log("DELETE_ADJUSTMENT_CATEGORY","ADJUSTMENT_CATEGORY",id,before.get(0),null);return ApiResponse.ok(null);
  }

  @GetMapping("/adjustment-tasks")
  public ApiResponse<List<Map<String,Object>>> tasks(@RequestParam(required=false)String periodType,@RequestParam(required=false)String periodKey,@RequestParam(required=false)String status,@RequestParam(required=false)Long batchId){
    manage();return ApiResponse.ok(service.tasks(periodType,periodKey,status,batchId));
  }

  @GetMapping("/adjustment-tasks/candidates")
  public ApiResponse<List<Map<String,Object>>> candidates(@RequestParam(required=false)Long batchId,@RequestParam(required=false)List<Long> businessUnitIds,@RequestParam(required=false)List<Long> classIds,@RequestParam(required=false)String keyword){
    manage();return ApiResponse.ok(service.employees(batchId,businessUnitIds,classIds,keyword));
  }

  @GetMapping("/adjustment-tasks/scope-preview")
  public ApiResponse<Map<String,Object>> previewScope(@RequestParam(required=false)Long batchId,@RequestParam(defaultValue="false")boolean all,@RequestParam(required=false)List<Long> batchIds,
    @RequestParam(required=false)List<Long> businessUnitIds,@RequestParam(required=false)List<Long> classIds,@RequestParam(required=false)List<Long> employeeIds,@RequestParam(defaultValue="10")Integer limit){
    manage();return ApiResponse.ok(service.previewScope(batchId,new AdjustmentService.Scope(all,safe(batchIds),safe(businessUnitIds),safe(classIds),safe(employeeIds)),limit==null?10:limit));
  }

  @GetMapping("/adjustment-tasks/{id}")
  public ApiResponse<Map<String,Object>> task(@PathVariable Long id){manage();return ApiResponse.ok(service.task(id,false));}

  @PostMapping("/adjustment-tasks")
  public ApiResponse<Long> createTask(@Valid @RequestBody TaskRequest q){
    manage();Long id=service.create(q.title(),q.adjustType(),q.periodType()==null?"MONTH":q.periodType(),q.periodKey(),q.batchId(),q.deadline(),q.maxClaimsPerEmployee(),q.note(),q.categoryIds(),toScope(q.scope()),SecurityUtils.current().id());
    audit.log("CREATE_ADJUSTMENT_TASK","ADJUSTMENT_TASK",id,null,q);return ApiResponse.ok(id);
  }

  @PutMapping("/adjustment-tasks/{id}")
  public ApiResponse<Void> updateTask(@PathVariable Long id,@Valid @RequestBody TaskRequest q){
    manage();service.update(id,q.title(),q.adjustType(),q.periodType()==null?"MONTH":q.periodType(),q.periodKey(),q.batchId(),q.deadline(),q.maxClaimsPerEmployee(),q.note(),q.categoryIds(),toScope(q.scope()),q.version(),SecurityUtils.current().id());
    audit.log("UPDATE_ADJUSTMENT_TASK","ADJUSTMENT_TASK",id,null,q);return ApiResponse.ok(null);
  }

  @PostMapping("/adjustment-tasks/{id}/publish")
  public ApiResponse<Void> publish(@PathVariable Long id,@Valid @RequestBody VersionRequest q){
    manage();service.publish(id,q.version());audit.log("PUBLISH_ADJUSTMENT_TASK","ADJUSTMENT_TASK",id,null,q);return ApiResponse.ok(null);
  }

  @PostMapping("/adjustment-tasks/{id}/close")
  public ApiResponse<Void> close(@PathVariable Long id,@Valid @RequestBody VersionRequest q){
    manage();service.close(id,q.version());audit.log("CLOSE_ADJUSTMENT_TASK","ADJUSTMENT_TASK",id,null,q);return ApiResponse.ok(null);
  }

  @DeleteMapping("/adjustment-tasks/{id}")
  public ApiResponse<Void> deleteTask(@PathVariable Long id,@RequestParam Integer version){
    manage();service.delete(id,version);audit.log("DELETE_ADJUSTMENT_TASK","ADJUSTMENT_TASK",id,null,Map.of("version",version));return ApiResponse.ok(null);
  }

  @GetMapping("/adjustment-tasks/{id}/claims")
  public ApiResponse<List<Map<String,Object>>> claims(@PathVariable Long id,@RequestParam(required=false)String status,@RequestParam(required=false)String keyword){
    manage();service.task(id,false);return ApiResponse.ok(service.claims(id,status,keyword));
  }

  @PostMapping("/adjustment-tasks/{id}/claims")
  public ApiResponse<Long> adminEntry(@PathVariable Long id,@Valid @RequestBody AdminEntryRequest q){
    manage();Long claim=service.adminEntry(id,q.employeeIds(),q.categoryId(),q.content(),q.points(),SecurityUtils.current().id());
    audit.log("ADMIN_ADJUSTMENT_CLAIM","ADJUSTMENT_CLAIM",claim,null,q);return ApiResponse.ok(claim);
  }

  @PostMapping("/adjustment-claims/{id}/review")
  public ApiResponse<Void> review(@PathVariable Long id,@Valid @RequestBody ReviewRequest q){
    manage();service.review(id,q.action(),q.awardedPoints(),q.comment(),SecurityUtils.current().id());audit.log("REVIEW_ADJUSTMENT_CLAIM","ADJUSTMENT_CLAIM",id,null,q);return ApiResponse.ok(null);
  }

  @PostMapping("/adjustment-claims/{id}/revoke")
  public ApiResponse<Void> revoke(@PathVariable Long id,@Valid @RequestBody RevokeRequest q){
    requireAdmin();service.revoke(id,q.reason(),SecurityUtils.current().id());audit.log("REVOKE_ADJUSTMENT_CLAIM","ADJUSTMENT_CLAIM",id,null,q);return ApiResponse.ok(null);
  }

  @GetMapping("/my-adjustment-tasks")
  public ApiResponse<List<Map<String,Object>>> myTasks(@RequestParam(required=false)String periodType){
    permissions.require(Permissions.EVALUATION_VIEW);long employee=myEmployee();permissions.requireEmployee(employee);
    return ApiResponse.ok(service.myTasks(employee,periodType));
  }

  @GetMapping("/my-adjustment-claims")
  public ApiResponse<List<Map<String,Object>>> myClaims(){
    permissions.require(Permissions.EVALUATION_VIEW);long employee=myEmployee();permissions.requireEmployee(employee);
    return ApiResponse.ok(service.myClaims(employee));
  }

  @PostMapping("/adjustment-claims")
  public ApiResponse<Long> submit(@Valid @RequestBody SubmitRequest q){
    permissions.require(Permissions.EVALUATION_VIEW);long employee=myEmployee();permissions.requireEmployee(employee);
    Long id=service.submit(q.taskId(),employee,new AdjustmentService.ClaimSubmission(employee,q.categoryId(),q.content(),q.evidenceFileId()),"EMPLOYEE",SecurityUtils.current().id());
    audit.log("SUBMIT_ADJUSTMENT_CLAIM","ADJUSTMENT_CLAIM",id,null,Map.of("taskId",q.taskId(),"categoryId",q.categoryId()));return ApiResponse.ok(id);
  }

  @PutMapping("/adjustment-claims/{id}")
  public ApiResponse<Void> resubmit(@PathVariable Long id,@Valid @RequestBody SubmitRequest q){
    permissions.require(Permissions.EVALUATION_VIEW);long employee=myEmployee();permissions.requireEmployee(employee);
    var row=db.queryForList("select employee_id from adjustment_claim where id=?",id);
    if(row.isEmpty())throw new BusinessException(404,"申报记录不存在");
    if(((Number)row.get(0).get("employee_id")).longValue()!=employee)throw new BusinessException(403,"只能修改本人申报");
    service.submit(q.taskId(),employee,new AdjustmentService.ClaimSubmission(employee,q.categoryId(),q.content(),q.evidenceFileId()),"EMPLOYEE",SecurityUtils.current().id());
    audit.log("UPDATE_ADJUSTMENT_CLAIM","ADJUSTMENT_CLAIM",id,null,q);return ApiResponse.ok(null);
  }

  @PostMapping("/adjustment-claims/{id}/withdraw")
  public ApiResponse<Void> withdraw(@PathVariable Long id){
    permissions.require(Permissions.EVALUATION_VIEW);long employee=myEmployee();permissions.requireEmployee(employee);
    service.withdraw(id,employee);audit.log("WITHDRAW_ADJUSTMENT_CLAIM","ADJUSTMENT_CLAIM",id,null,null);return ApiResponse.ok(null);
  }
}
