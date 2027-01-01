package com.talent.platform.evaluation;

import com.talent.platform.common.ApiResponse;
import com.talent.platform.common.BusinessException;
import com.talent.platform.master.QualitativeTagDictionary;
import com.talent.platform.security.AuditService;
import com.talent.platform.security.PermissionService;
import com.talent.platform.security.Permissions;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * 定性评价画像标签的字典维护（方案 §7）。
 * 培训管理员没有 master:manage，因此不走「字典值管理」的权限，改用 evaluation:manage 的专用接口；
 * 数据仍写 dictionary_item，只允许两个定性标签 type_code，不放开 master:manage。
 */
@RestController
@RequestMapping("/api/v1/evaluation/qualitative/tags")
public class QualitativeTagController {
  private final JdbcTemplate db;
  private final PermissionService permissions;
  private final AuditService audit;

  public QualitativeTagController(JdbcTemplate db,PermissionService permissions,AuditService audit){
    this.db=db;this.permissions=permissions;this.audit=audit;
  }

  public record TagValueRequest(@NotBlank @Size(max=64) String label,@Min(-9999) @Max(9999) Integer sortOrder,Boolean enabled){}
  public record CreateTagRequest(@NotBlank @Pattern(regexp="POSITIVE|NEGATIVE") String kind,@NotBlank @Size(max=64) String label,@Min(-9999) @Max(9999) Integer sortOrder,Boolean enabled){}
  public record TagItemView(long id,String kind,String label,int sortOrder,boolean enabled){}

  @GetMapping
  public ApiResponse<List<TagItemView>> list(@RequestParam(defaultValue="false") boolean includeDisabled){
    permissions.require(Permissions.EVALUATION_MANAGE);
    return ApiResponse.ok(items(includeDisabled));
  }

  @PostMapping
  @Transactional
  public ApiResponse<Long> create(@Valid @RequestBody CreateTagRequest request){
    permissions.require(Permissions.EVALUATION_MANAGE);
    String typeCode=QualitativeTagDictionary.typeCode(request.kind());
    if(typeCode==null)throw new BusinessException(400,"标签方向只能是正向或反向");
    String label=request.label().trim();
    int sortOrder=request.sortOrder()==null?0:request.sortOrder();
    boolean enabled=request.enabled()==null||request.enabled();
    Integer exists=db.queryForObject("select count(*) from dictionary_item where type_code=? and item_value=?",Integer.class,typeCode,label);
    if(exists!=null&&exists>0)throw new BusinessException(409,"同一方向下已存在同名标签："+label);
    db.update("insert into dictionary_item(type_code,item_value,label,sort_order,enabled) values(?,?,?,?,?)",typeCode,label,label,sortOrder,enabled);
    Long id=db.queryForObject("select last_insert_id()",Long.class);
    audit.log("CREATE_QUALITATIVE_TAG","DICTIONARY_VALUE",id,null,Map.of("typeCode",typeCode,"kind",request.kind(),"label",label,"sortOrder",sortOrder,"enabled",enabled));
    return ApiResponse.ok(id);
  }

  @PutMapping("/{id}")
  @Transactional
  public ApiResponse<Void> update(@PathVariable Long id,@Valid @RequestBody TagValueRequest request){
    permissions.require(Permissions.EVALUATION_MANAGE);
    Map<String,Object> before=tagRow(id);
    String label=request.label().trim();
    int sortOrder=request.sortOrder()==null?0:request.sortOrder();
    boolean enabled=request.enabled()==null||request.enabled();
    String typeCode=String.valueOf(before.get("type_code"));
    if(!label.equals(String.valueOf(before.get("label")))){
      Integer exists=db.queryForObject("select count(*) from dictionary_item where type_code=? and item_value=? and id<>?",Integer.class,typeCode,label,id);
      if(exists!=null&&exists>0)throw new BusinessException(409,"同一方向下已存在同名标签："+label);
    }
    db.update("update dictionary_item set label=?,sort_order=?,enabled=? where id=?",label,sortOrder,enabled,id);
    audit.log("UPDATE_QUALITATIVE_TAG","DICTIONARY_VALUE",id,before,Map.of("typeCode",typeCode,"label",label,"sortOrder",sortOrder,"enabled",enabled));
    return ApiResponse.ok(null);
  }

  private List<TagItemView> items(boolean includeDisabled){
    String enabledFilter=includeDisabled?"":" and enabled=true";
    return db.queryForList("select id,type_code,label,sort_order,enabled from dictionary_item where type_code in (?,?)"+enabledFilter+" order by type_code,sort_order,label,id",QualitativeTagDictionary.POSITIVE_TYPE,QualitativeTagDictionary.NEGATIVE_TYPE)
      .stream()
      .map(row->new TagItemView(((Number)row.get("id")).longValue(),QualitativeTagDictionary.kind(String.valueOf(row.get("type_code"))),String.valueOf(row.get("label")),
        row.get("sort_order")==null?0:((Number)row.get("sort_order")).intValue(),truthy(row.get("enabled"))))
      .toList();
  }

  /** 只允许改这两个 type_code 的行，避免借标签接口改到别的字典。 */
  private Map<String,Object> tagRow(Long id){
    List<Map<String,Object>> rows=db.queryForList("select id,type_code,item_value,label,sort_order,enabled from dictionary_item where id=? for update",id);
    if(rows.isEmpty()||!QualitativeTagDictionary.isTagType(String.valueOf(rows.get(0).get("type_code"))))throw new BusinessException(404,"标签不存在");
    return rows.get(0);
  }

  private boolean truthy(Object value){return Boolean.TRUE.equals(value)||value instanceof Number number&&number.intValue()!=0;}
}
