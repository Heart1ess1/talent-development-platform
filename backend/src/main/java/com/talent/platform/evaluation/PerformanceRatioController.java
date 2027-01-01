package com.talent.platform.evaluation;

import com.talent.platform.common.ApiResponse;
import com.talent.platform.security.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.Map;

/**
 * 绩效等级比例配置：按周期类型维护全局默认，并可给个别批次覆盖。
 * <p>只改「之后新建结算组」用的默认值，不会回溯已发布期间；权限与绩效划分同档（evaluation:manage）。
 */
@RestController
@RequestMapping("/api/v1/evaluation/performance/ratios")
@org.springframework.transaction.annotation.Transactional(isolation=org.springframework.transaction.annotation.Isolation.READ_COMMITTED)
public class PerformanceRatioController {
  private final PerformanceRatioService service;
  private final PermissionService permissions;
  private final AuditService audit;
  public PerformanceRatioController(PerformanceRatioService service,PermissionService permissions,AuditService audit){this.service=service;this.permissions=permissions;this.audit=audit;}
  public record Configuration(@NotBlank @Pattern(regexp="MONTH|QUARTER") String periodType,Long batchId,@NotNull BigDecimal ratioA,@NotNull BigDecimal ratioB,@NotNull BigDecimal ratioC){}
  private void manage(){permissions.require(Permissions.EVALUATION_MANAGE);}

  @GetMapping public ApiResponse<?> overview(){manage();return ApiResponse.ok(service.overview());}
  @PutMapping public ApiResponse<?> save(@Valid @RequestBody Configuration q){
    manage();var saved=service.save(q.periodType(),q.batchId(),q.ratioA(),q.ratioB(),q.ratioC());
    audit.log("SAVE_PERFORMANCE_RATIO","PERFORMANCE_RATIO_CONFIG",q.batchId(),null,Map.of("periodType",q.periodType(),"scope",q.batchId()==null?"GLOBAL":q.batchId(),"ratioA",q.ratioA(),"ratioB",q.ratioB(),"ratioC",q.ratioC()));
    return ApiResponse.ok(saved);
  }
  @DeleteMapping public ApiResponse<?> remove(@RequestParam String periodType,@RequestParam long batchId){
    manage();service.remove(periodType,batchId);
    audit.log("DELETE_PERFORMANCE_RATIO","PERFORMANCE_RATIO_CONFIG",batchId,null,Map.of("periodType",periodType,"batchId",batchId));
    return ApiResponse.ok(service.overview());
  }
}
