package com.talent.platform.evaluation;

import com.talent.platform.common.ApiResponse;
import com.talent.platform.security.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.Map;
import java.util.Set;

/** 季度绩效划分：与月度同一套预览、发布、重开流程，数据独立存放在 quarterly_performance_*。 */
@RestController
@RequestMapping("/api/v1/evaluation/quarter/performance")
@org.springframework.transaction.annotation.Transactional(isolation=org.springframework.transaction.annotation.Isolation.READ_COMMITTED)
public class QuarterlyPerformanceController {
  private final QuarterlyPerformanceService service;
  private final PermissionService permissions;
  private final AuditService audit;
  public QuarterlyPerformanceController(QuarterlyPerformanceService service,PermissionService permissions,AuditService audit){this.service=service;this.permissions=permissions;this.audit=audit;}
  public record Configuration(@NotNull Long batchId,@NotBlank @Pattern(regexp="[0-9]{4}-Q[1-4]") String quarter,@NotNull BigDecimal ratioA,@NotNull BigDecimal ratioB,@NotNull BigDecimal ratioC){}
  public record Participation(@NotNull Boolean participating,@Size(max=1000) String reason){}
  public record Reason(@NotBlank @Size(max=1000) String reason){}
  public record Publication(@NotBlank String reviewToken){}
  private void manage(){permissions.require(Permissions.EVALUATION_MANAGE);}

  @GetMapping public ApiResponse<?> list(@RequestParam long batchId,@RequestParam String quarter){manage();return ApiResponse.ok(service.list(batchId,quarter));}
  @GetMapping("/defaults") public ApiResponse<?> defaults(@RequestParam long batchId,@RequestParam String quarter){manage();return ApiResponse.ok(service.defaults(batchId,quarter));}
  @GetMapping("/{id}") public ApiResponse<?> detail(@PathVariable long id){manage();return ApiResponse.ok(service.detail(id));}
  @PutMapping public ApiResponse<?> save(@Valid @RequestBody Configuration q){manage();long id=service.save(q.batchId(),q.quarter(),q.ratioA(),q.ratioB(),q.ratioC());audit.log("SAVE_QUARTERLY_PERFORMANCE","QUARTERLY_PERFORMANCE",id,null,q);return ApiResponse.ok(service.detail(id));}
  @PostMapping("/{id}/roster/refresh") public ApiResponse<?> refresh(@PathVariable long id){manage();service.refreshRoster(id);audit.log("REFRESH_QUARTERLY_PERFORMANCE_ROSTER","QUARTERLY_PERFORMANCE",id,null,null);return ApiResponse.ok(service.detail(id));}
  @PutMapping("/{id}/members/{employeeId}") public ApiResponse<?> participation(@PathVariable long id,@PathVariable long employeeId,@Valid @RequestBody Participation q){manage();service.participation(id,employeeId,q.participating(),q.reason());audit.log("UPDATE_QUARTERLY_PERFORMANCE_PARTICIPATION","QUARTERLY_PERFORMANCE",id,null,Map.of("employeeId",employeeId,"request",q));return ApiResponse.ok(service.detail(id));}
  @PostMapping("/{id}/preview") public ApiResponse<?> preview(@PathVariable long id){manage();return ApiResponse.ok(service.preview(id));}
  @PostMapping("/{id}/publish") public ApiResponse<?> publish(@PathVariable long id,@Valid @RequestBody Publication q){manage();service.publish(id,q.reviewToken());audit.log("PUBLISH_QUARTERLY_PERFORMANCE","QUARTERLY_PERFORMANCE",id,null,null);return ApiResponse.ok(null);}
  @PostMapping("/{id}/reopen") public ApiResponse<?> reopen(@PathVariable long id,@Valid @RequestBody Reason q){manage();if(!Set.of("ADMIN","SUPER_ADMIN").contains(SecurityUtils.current().role()))throw new com.talent.platform.common.BusinessException(403,"仅管理员可重开绩效结果");long reopened=service.reopen(id,q.reason());audit.log("REOPEN_QUARTERLY_PERFORMANCE","QUARTERLY_PERFORMANCE",reopened,null,q);return ApiResponse.ok(service.detail(reopened));}
}
