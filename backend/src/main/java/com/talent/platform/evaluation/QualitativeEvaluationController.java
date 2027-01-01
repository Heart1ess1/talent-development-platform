package com.talent.platform.evaluation;

import com.talent.platform.common.ApiResponse;
import com.talent.platform.security.AuditService;
import com.talent.platform.security.PermissionService;
import com.talent.platform.security.Permissions;
import com.talent.platform.security.SecurityUtils;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

/** 定性评价打分：待办里的定性任务只认本组接口，八维提交入口不允许提交定性评价。 */
@RestController
@RequestMapping("/api/v1/evaluation/qualitative")
public class QualitativeEvaluationController {
  private final QualitativeEvaluationService service;
  private final PermissionService permissions;
  private final AuditService audit;

  public QualitativeEvaluationController(QualitativeEvaluationService service,PermissionService permissions,AuditService audit){
    this.service=service;this.permissions=permissions;this.audit=audit;
  }

  public record DimensionScoreRequest(@NotBlank @Size(max=32) String dimensionCode,@NotNull @DecimalMin("0") @DecimalMax("100") @Digits(integer=5,fraction=2) BigDecimal score){}
  public record SubmitRequest(@NotNull Long taskId,@NotNull @Pattern(regexp="MONTH|QUARTER") String period,@NotEmpty List<@Valid DimensionScoreRequest> scores,@Size(max=1000) String comment){}
  public record TagItemRequest(@NotBlank @Pattern(regexp="POSITIVE|NEGATIVE") String tagKind,@NotNull Long tagItemId){}
  /** 正/反向各最多 5 个，总上限 10；不传 tags 表示清空该评分人的标签。 */
  public record TagsRequest(@NotNull Long taskId,@NotNull @Pattern(regexp="MONTH|QUARTER") String period,@NotNull @Size(max=10) List<@Valid TagItemRequest> tags){}

  @GetMapping("/task")
  public ApiResponse<Map<String,Object>> task(@RequestParam long taskId,@RequestParam(defaultValue="MONTH") @Pattern(regexp="MONTH|QUARTER") String period){
    permissions.require(Permissions.EVALUATION_SUBMIT);
    return ApiResponse.ok(service.task(period,taskId));
  }

  @PutMapping("/task/scores")
  public ApiResponse<Map<String,Object>> submit(@Valid @RequestBody SubmitRequest request){
    permissions.require(Permissions.EVALUATION_SUBMIT);
    List<QualitativeEvaluationService.DimensionScoreInput> scores=request.scores().stream().map(x->new QualitativeEvaluationService.DimensionScoreInput(x.dimensionCode(),x.score())).toList();
    Map<String,Object> result=service.submit(request.period(),request.taskId(),scores,request.comment());
    audit.log("SUBMIT_QUALITATIVE_SCORES","QUALITATIVE_REVIEW",Long.valueOf(String.valueOf(result.get("reviewId"))),null,Map.of("taskId",request.taskId(),"period",request.period(),"totalScore",result.get("totalScore"),"operator",SecurityUtils.current().id()));
    return ApiResponse.ok(result);
  }

  /** 画像标签：只写标签，不影响四维得分与综合分；必须先是该任务的 ACTIVE 评分人且角色 tag_enabled=true。 */
  @PutMapping("/task/tags")
  public ApiResponse<Map<String,Object>> tags(@Valid @RequestBody TagsRequest request){
    permissions.require(Permissions.EVALUATION_SUBMIT);
    List<QualitativeEvaluationService.TagInput> tags=request.tags().stream().map(x->new QualitativeEvaluationService.TagInput(x.tagKind(),x.tagItemId())).toList();
    Map<String,Object> result=service.saveTags(request.period(),request.taskId(),tags);
    audit.log("SUBMIT_QUALITATIVE_TAGS","QUALITATIVE_REVIEW",Long.valueOf(String.valueOf(result.get("reviewId"))),null,
      Map.of("taskId",request.taskId(),"period",request.period(),"positive",result.get("positive"),"negative",result.get("negative"),"operator",SecurityUtils.current().id()));
    return ApiResponse.ok(result);
  }

  /** 画像「综合评价」页的定性评价与标签：按周期聚合，员工本人（SELF）只看已发布周期。 */
  @GetMapping("/portrait")
  public ApiResponse<List<Map<String,Object>>> portrait(@RequestParam long employeeId,@RequestParam(defaultValue="6")int limit){
    permissions.require(Permissions.EMPLOYEE_PORTRAIT_VIEW);
    permissions.requireEmployee(employeeId);
    return ApiResponse.ok(service.portrait(employeeId,limit));
  }
}
