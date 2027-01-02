package com.talent.platform.evaluation;

import com.talent.platform.common.ApiResponse;
import com.talent.platform.security.AuditService;
import com.talent.platform.security.PermissionService;
import com.talent.platform.security.Permissions;
import com.talent.platform.security.SecurityUtils;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/evaluation/assignments")
public class EvaluationAssignmentController {
  private final EvaluationAssignmentService service;
  private final PermissionService permissions;
  private final AuditService audit;

  public EvaluationAssignmentController(EvaluationAssignmentService service,PermissionService permissions,AuditService audit){this.service=service;this.permissions=permissions;this.audit=audit;}

  public record GenerateRequest(@NotNull YearMonth month,LocalDateTime dueAt,String scheduleMode,LocalDateTime startsAt,java.time.LocalDate baseDate,Integer offsetDays){}
  public record AssignRequest(
    @NotEmpty List<@NotNull Long> taskIds,
    List<@NotNull Long> reviewerIds,
    @Pattern(regexp="REPLACE|ADD") String mode,
    LocalDateTime dueAt,
    @Size(max=500) String note){}
  public record QuarterAssignRequest(
    @NotEmpty List<@NotNull Long> taskIds,
    List<@NotNull Long> reviewerIds,
    @Pattern(regexp="REPLACE|ADD") String mode){}
  public record QuarterGenerateRequest(@NotNull @Pattern(regexp="[0-9]{4}-Q[1-4]") String quarter,LocalDateTime dueAt){}
  public record ScopeRuleRequest(
    @NotNull YearMonth month,
    @NotNull @Pattern(regexp="STATION|SKILL_MENTOR|TECH_MANAGER|AREA_MANAGER|CLASS_TEACHER") String component,
    @NotNull @Pattern(regexp="ALL|BATCH|BUSINESS_UNIT") String targetType,
    Long targetId,
    @NotEmpty List<@NotNull Long> reviewerIds,
    LocalDateTime dueAt,
    @Size(max=500) String note){}

  @GetMapping("/overview")
  public ApiResponse<List<Map<String,Object>>> overview(@RequestParam YearMonth month){
    permissions.require(Permissions.EVALUATION_MANAGE);return ApiResponse.ok(service.overview(month));
  }

  @GetMapping("/scope-rules")
  public ApiResponse<List<Map<String,Object>>> scopeRules(@RequestParam YearMonth month,@RequestParam String component){
    permissions.require(Permissions.EVALUATION_MANAGE);return ApiResponse.ok(service.scopeRules(month,component));
  }

  @GetMapping
  public ApiResponse<List<Map<String,Object>>> list(@RequestParam YearMonth month,@RequestParam(required=false)String component,@RequestParam(required=false)String status,@RequestParam(required=false)Long reviewerId,@RequestParam(required=false)String keyword){
    permissions.require(Permissions.EVALUATION_MANAGE);return ApiResponse.ok(service.list(month,component,status,reviewerId,keyword));
  }

  @GetMapping("/{id}")
  public ApiResponse<Map<String,Object>> detail(@PathVariable Long id){permissions.require(Permissions.EVALUATION_MANAGE);return ApiResponse.ok(service.detail(id));}

  /** 仅例外：自动匹配不到评分人或评分人失效的任务；includeAll=true 时返回当期全部评分任务。 */
  @GetMapping("/exceptions")
  public ApiResponse<Map<String,Object>> exceptions(
    @RequestParam(defaultValue="MONTH") @Pattern(regexp="MONTH|QUARTER") String period,
    @RequestParam(required=false) YearMonth month,
    @RequestParam(required=false) @Pattern(regexp="[0-9]{4}-Q[1-4]") String quarter,
    @RequestParam(defaultValue="false") boolean includeAll){
    permissions.require(Permissions.EVALUATION_MANAGE);
    boolean isQuarter="QUARTER".equals(period);
    if(isQuarter&&quarter==null)throw new com.talent.platform.common.BusinessException(400,"请选择季度");
    if(!isQuarter&&month==null)throw new com.talent.platform.common.BusinessException(400,"请选择月份");
    return ApiResponse.ok(service.exceptions(period,month,quarter,includeAll));
  }

  @GetMapping("/quarter/{id}")
  public ApiResponse<Map<String,Object>> quarterDetail(@PathVariable Long id){permissions.require(Permissions.EVALUATION_MANAGE);return ApiResponse.ok(service.quarterDetail(id));}

  @PutMapping("/quarter/reviewers")
  public ApiResponse<Void> assignQuarter(@Valid @RequestBody QuarterAssignRequest request){
    permissions.require(Permissions.EVALUATION_MANAGE);service.assignQuarter(request.taskIds(),request.reviewerIds(),request.mode());audit.log("ASSIGN_QUARTER_EVALUATION_REVIEWERS","EVALUATION_QUARTER_RATING_TASK",null,null,request);return ApiResponse.ok(null);
  }

  @PostMapping("/generate-quarter")
  public ApiResponse<Integer> generateQuarter(@Valid @RequestBody QuarterGenerateRequest request){
    permissions.require(Permissions.EVALUATION_MANAGE);
    int created=service.generateQuarter(request.quarter(),request.dueAt(),SecurityUtils.current().id());
    audit.log("GENERATE_QUARTER_EVALUATION_RATING_TASKS","EVALUATION_QUARTER",null,null,Map.of("quarter",request.quarter(),"created",created));
    return ApiResponse.ok(created);
  }

  @GetMapping("/reviewers")
  public ApiResponse<List<Map<String,Object>>> reviewers(@RequestParam String component){permissions.require(Permissions.EVALUATION_MANAGE);return ApiResponse.ok(service.reviewerOptions(component));}

  /** 我的评分任务：月度按 month、季度按 quarter，定性评价任务走同一入口；已关闭（方案删除/作废）的任务不再下发。 */
  @GetMapping("/mine")
  public ApiResponse<List<Map<String,Object>>> mine(
    @RequestParam(required=false) YearMonth month,
    @RequestParam(required=false) @Pattern(regexp="[0-9]{4}-Q[1-4]") String quarter,
    @RequestParam(defaultValue="MONTH") @Pattern(regexp="MONTH|QUARTER") String period,
    @RequestParam(required=false)String status,@RequestParam(required=false)String component){
    permissions.require(Permissions.EVALUATION_SUBMIT);
    if("QUARTER".equals(period)){
      if(quarter==null)throw new com.talent.platform.common.BusinessException(400,"请选择季度");
      return ApiResponse.ok(service.quarterList(quarter,component,status,SecurityUtils.current().id(),null,true));
    }
    if(month==null)throw new com.talent.platform.common.BusinessException(400,"请选择月份");
    return ApiResponse.ok(service.list(month,component,status,SecurityUtils.current().id(),null,true));
  }

  @PostMapping("/generate")
  public ApiResponse<Integer> generate(@Valid @RequestBody GenerateRequest request){
    permissions.require(Permissions.EVALUATION_MANAGE);int created=service.generateScheduled(request.month(),com.talent.platform.schedule.TimeWindow.resolve(request.scheduleMode(),request.startsAt(),request.dueAt()==null?request.month().atEndOfMonth().atTime(23,59,59):request.dueAt(),request.baseDate(),request.offsetDays(),com.talent.platform.schedule.TimeWindow.now()),request.baseDate(),request.offsetDays());audit.log("GENERATE_EVALUATION_RATING_TASKS","EVALUATION_MONTH",null,null,Map.of("month",request.month(),"created",created));return ApiResponse.ok(created);
  }

  @PutMapping("/reviewers")
  public ApiResponse<Void> assign(@Valid @RequestBody AssignRequest request){
    if(request.dueAt()!=null)throw new com.talent.platform.common.BusinessException(400,"请通过调整时限入口设置评分任务时间并填写原因");
    permissions.require(Permissions.EVALUATION_MANAGE);service.assign(request.taskIds(),request.reviewerIds(),request.mode(),request.dueAt(),request.note());audit.log("ASSIGN_EVALUATION_REVIEWERS","EVALUATION_RATING_TASK",null,null,request);return ApiResponse.ok(null);
  }

  @PutMapping("/scope-rules")
  public ApiResponse<Long> saveScopeRule(@Valid @RequestBody ScopeRuleRequest request){
    if(request.dueAt()!=null)throw new com.talent.platform.common.BusinessException(400,"请通过调整时限入口设置评分任务时间并填写原因");
    permissions.require(Permissions.EVALUATION_MANAGE);Long id=service.saveScopeRule(request.month(),request.component(),request.targetType(),request.targetId(),request.reviewerIds(),request.dueAt(),request.note());audit.log("SAVE_EVALUATION_REVIEWER_SCOPE","EVALUATION_REVIEWER_SCOPE",id,null,request);return ApiResponse.ok(id);
  }

  @DeleteMapping("/scope-rules/{id}")
  public ApiResponse<Void> deleteScopeRule(@PathVariable Long id){
    permissions.require(Permissions.EVALUATION_MANAGE);Map<String,Object> before=service.deleteScopeRule(id);audit.log("DELETE_EVALUATION_REVIEWER_SCOPE","EVALUATION_REVIEWER_SCOPE",id,before,null);return ApiResponse.ok(null);
  }
}
