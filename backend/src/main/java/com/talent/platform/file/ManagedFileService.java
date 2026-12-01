package com.talent.platform.file;

import com.talent.platform.common.BusinessException;
import com.talent.platform.common.PageResult;
import com.talent.platform.security.AuditService;
import com.talent.platform.security.CurrentUser;
import com.talent.platform.security.PermissionService;
import com.talent.platform.security.Permissions;
import com.talent.platform.security.SecurityUtils;
import com.talent.platform.storage.DocumentConversionService;
import com.talent.platform.storage.FileStorageService;
import com.talent.platform.storage.UploadTicketService;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Service
public class ManagedFileService {
  private static final Set<String> SCOPE_TYPES = Set.of(
      "ALL", "ROLE", "BATCH", "BUSINESS_UNIT", "STATION", "EMPLOYEE");
  /** 当前支持的可见范围类型；历史 CLASS、CLASS_POSITION 数据保留但不参与解析。 */
  private static final String SUPPORTED_SCOPE_TYPES = "'ALL','ROLE','BATCH','BUSINESS_UNIT','STATION','EMPLOYEE'";
  private static final Set<String> FILE_STATUSES = Set.of("DRAFT", "ACTIVE", "ARCHIVED");

  private final JdbcTemplate db;
  private final FileStorageService storage;
  private final UploadTicketService uploadTickets;
  private final AuditService audit;
  private final FileValidationService validation;

  public ManagedFileService(JdbcTemplate db, FileStorageService storage,
                            UploadTicketService uploadTickets, AuditService audit,
                            FileValidationService validation) {
    this.db = db;
    this.storage = storage;
    this.uploadTickets = uploadTickets;
    this.audit = audit;
    this.validation = validation;
  }

  public record ScopeInput(String type, String value) {}

  public record MetadataRequest(
      String originalName,
      String contentType,
      long size,
      String category,
      String description,
      Boolean requiresApproval,
      List<ScopeInput> scopes) {}

  public record UpdateRequest(
      String category,
      String description,
      Boolean requiresApproval,
      List<ScopeInput> scopes) {}

  public record StatusRequest(String status) {}

  public record DirectUploadRequest(String originalName, String contentType, long size) {}

  @Transactional
  public Long createDraft(MetadataRequest request) {
    String name = requireName(request.originalName());
    validation.validateMetadata(name, request.size());
    Set<String> scopes = validateScopes(request.scopes(), true);
    boolean requiresApproval = request.requiresApproval() == null || request.requiresApproval();
    db.update("""
        insert into managed_file(
          original_name,content_type,size,storage_key,category,description,
          requires_approval,status,uploaded_by
        ) values(?,?,?,null,?,?,?,'DRAFT',?)
        """, name, trimToNull(request.contentType()), request.size(), trimToNull(request.category()),
        trimToNull(request.description()), requiresApproval, SecurityUtils.current().id());
    Long id = lastId();
    saveScopes(id, scopes);
    audit.log("CREATE_MANAGED_FILE", "MANAGED_FILE", id, null,
        Map.of("name", name, "size", request.size()));
    return id;
  }

  @Transactional
  public void uploadContent(Long id, MultipartFile file) {
    requireDraft(id);
    String name = requireName(file.getOriginalFilename());
    validation.validateMetadata(name, file.getSize());
    byte[] bytes;
    try {
      bytes = file.getBytes();
    } catch (IOException exception) {
      throw new BusinessException(400, "文件读取失败，请重新上传");
    }
    validation.validateContent(name, bytes);
    var stored = storage.store(file);
    try {
      int updated = db.update("""
          update managed_file
          set original_name=?,content_type=?,size=?,storage_key=?,status='ACTIVE'
          where id=? and status='DRAFT'
          """, name, stored.contentType(), stored.size(), stored.key(), id);
      if (updated == 0) throw new BusinessException(409, "该文件已完成上传，不能重复提交");
      audit.log("UPLOAD_MANAGED_FILE", "MANAGED_FILE", id, null,
          Map.of("name", name, "transfer", "SERVER"));
    } catch (RuntimeException exception) {
      storage.delete(stored.key());
      throw exception;
    }
  }

  public UploadTicketService.UploadTicket issueUploadTicket(Long id, DirectUploadRequest request) {
    requireDraft(id);
    String name = requireName(request.originalName());
    validation.validateMetadata(name, request.size());
    return uploadTickets.issue("managed-file", id, name, request.contentType(), request.size());
  }

  @Transactional
  public void completeDirectUpload(Long id, UUID ticketId) {
    requireDraft(id);
    var upload = uploadTickets.consume(ticketId, "managed-file", id);
    validation.validateMetadata(upload.originalName(), upload.size());
    try (var input = storage.load(upload.storageKey()).getInputStream()) {
      validation.validateContent(upload.originalName(), input.readAllBytes());
    } catch (IOException exception) {
      storage.delete(upload.storageKey());
      throw new BusinessException(400, "文件内容与格式不符或文件已损坏");
    }
    int updated = db.update("""
        update managed_file
        set original_name=?,content_type=?,size=?,storage_key=?,status='ACTIVE'
        where id=? and status='DRAFT'
        """, upload.originalName(), upload.contentType(), upload.size(), upload.storageKey(), id);
    if (updated == 0) {
      storage.delete(upload.storageKey());
      throw new BusinessException(409, "该文件已完成上传，不能重复提交");
    }
    audit.log("UPLOAD_MANAGED_FILE", "MANAGED_FILE", id, null,
        Map.of("name", upload.originalName(), "transfer", "OSS_DIRECT"));
  }

  @Transactional
  public void update(Long id, UpdateRequest request) {
    var before = requireFile(id);
    if (request.scopes() != null && request.scopes().isEmpty()) {
      throw new BusinessException(400, "请至少配置一个可见范围");
    }
    Set<String> scopes = request.scopes() == null ? Set.of() : validateScopes(request.scopes(), true);
    boolean requiresApproval = request.requiresApproval() == null
        ? asBoolean(before.get("requires_approval"))
        : request.requiresApproval();
    db.update("""
        update managed_file set category=?,description=?,requires_approval=? where id=?
        """, trimToNull(request.category()), trimToNull(request.description()), requiresApproval, id);
    if (request.scopes() != null) saveScopes(id, scopes);
    audit.log("UPDATE_MANAGED_FILE", "MANAGED_FILE", id, before, request);
  }

  public void updateStatus(Long id, String status) {
    String target = status == null ? "" : status.toUpperCase(Locale.ROOT);
    if (!Set.of("ACTIVE", "ARCHIVED").contains(target)) {
      throw new BusinessException(400, "文件状态仅支持上架或归档");
    }
    var before = requireFile(id);
    if ("ACTIVE".equals(target) && before.get("storage_key") == null) {
      throw new BusinessException(400, "文件尚未上传完成，不能上架");
    }
    db.update("update managed_file set status=? where id=?", target, id);
    audit.log("ACTIVE".equals(target) ? "PUBLISH_MANAGED_FILE" : "ARCHIVE_MANAGED_FILE",
        "MANAGED_FILE", id, before, Map.of("status", target));
  }

  public void archive(Long id) {
    var before = requireFile(id);
    if ("ARCHIVED".equals(String.valueOf(before.get("status")))) return;
    db.update("update managed_file set status='ARCHIVED' where id=?", id);
    audit.log("ARCHIVE_MANAGED_FILE", "MANAGED_FILE", id, before, null);
  }

  public PageResult<Map<String, Object>> manageList(
      String keyword, String category, String status, int page, int size) {
    int safePage = Math.max(1, page);
    int safeSize = Math.min(100, Math.max(1, size));
    var where = new StringBuilder(" from managed_file f left join sys_user u on u.id=f.uploaded_by where 1=1");
    var args = new ArrayList<Object>();
    appendFilters(where, args, keyword, category, status);
    Long total = db.queryForObject("select count(*)" + where, Long.class, args.toArray());
    var pageArgs = new ArrayList<>(args);
    pageArgs.add(safeSize);
    pageArgs.add((safePage - 1) * safeSize);
    var rows = db.queryForList("""
        select f.id,f.original_name,f.content_type,f.size,f.category,f.description,
          f.requires_approval,f.status,f.created_at,coalesce(u.display_name,'已注销') uploader_name,
          (select count(*) from file_download_request r where r.file_id=f.id and r.status='PENDING') pending_requests,
          (select count(*) from file_download_log l where l.file_id=f.id) download_count
        """ + where + " order by f.id desc limit ? offset ?", pageArgs.toArray());
    decorate(rows);
    return new PageResult<>(rows, total == null ? 0L : total, safePage, safeSize);
  }

  public Map<String, Object> summary() {
    return db.queryForMap("""
        select
          (select count(*) from managed_file where status='ACTIVE') activeFiles,
          (select count(*) from managed_file where status='ARCHIVED') archivedFiles,
          (select count(*) from file_download_request where status='PENDING') pendingRequests,
          (select count(*) from file_download_log where downloaded_at>=date_sub(now(),interval 30 day)) downloads30d
        """);
  }

  public Map<String, Object> detail(Long id) {
    var file = requireFile(id);
    file.put("scopes", db.queryForList("""
        select scope_type,scope_value from managed_file_scope where file_id=? order by scope_type,scope_value
        """, id));
    file.put("previewable", DocumentConversionService.previewable(String.valueOf(file.get("original_name"))));
    return file;
  }

  public PageResult<Map<String, Object>> available(String keyword, int page, int size) {
    var user = SecurityUtils.current();
    int safePage = Math.max(1, page);
    int safeSize = Math.min(100, Math.max(1, size));
    boolean manager = user.can(Permissions.FILE_MANAGE);
    var where = new StringBuilder(" from managed_file f left join sys_user u on u.id=f.uploaded_by where f.status='ACTIVE'");
    var args = new ArrayList<Object>();
    if (keyword != null && !keyword.isBlank()) {
      where.append(" and (f.original_name like ? or coalesce(f.description,'') like ? or coalesce(f.category,'') like ?)");
      String pattern = "%" + keyword.trim() + "%";
      args.add(pattern);
      args.add(pattern);
      args.add(pattern);
    }
    if (!manager) {
      var access = visibleScopeClause(user);
      where.append(" and exists(select 1 from managed_file_scope s where s.file_id=f.id and ")
          .append(access.sql()).append(")");
      args.addAll(access.args());
    }
    Long total = db.queryForObject("select count(*)" + where, Long.class, args.toArray());
    var pageArgs = new ArrayList<>(args);
    pageArgs.add(safeSize);
    pageArgs.add((safePage - 1) * safeSize);
    var rows = db.queryForList("""
        select f.id,f.original_name,f.content_type,f.size,f.category,f.description,
          f.requires_approval,f.created_at,coalesce(u.display_name,'已注销') uploader_name
        """ + where + " order by f.created_at desc,f.id desc limit ? offset ?", pageArgs.toArray());
    decorate(rows);
    return new PageResult<>(rows, total == null ? 0L : total, safePage, safeSize);
  }

  /** 校验当前身份能否看到该文件；管理员可直接看到全部已上架文件。 */
  public Map<String, Object> requireVisible(Long id) {
    var rows = db.queryForList("select * from managed_file where id=?", id);
    if (rows.isEmpty() || !"ACTIVE".equals(String.valueOf(rows.get(0).get("status")))) {
      throw new BusinessException(404, "文件不存在或已下架");
    }
    var file = new LinkedHashMap<>(rows.get(0));
    var user = SecurityUtils.current();
    if (user.can(Permissions.FILE_MANAGE)) return file;
    var access = visibleScopeClause(user);
    var args = new ArrayList<Object>();
    args.add(id);
    args.addAll(access.args());
    Integer count = db.queryForObject("""
        select count(*) from managed_file_scope s where s.file_id=? and
        """ + access.sql(), Integer.class, args.toArray());
    if (count == null || count == 0) throw new AccessDeniedException("您不在该文件的可见范围内");
    return file;
  }

  public Map<String, Object> requireFile(Long id) {
    var rows = db.queryForList("select * from managed_file where id=?", id);
    if (rows.isEmpty()) throw new BusinessException(404, "文件不存在");
    return new LinkedHashMap<>(rows.get(0));
  }

  private void requireDraft(Long id) {
    var file = requireFile(id);
    if (!"DRAFT".equals(String.valueOf(file.get("status")))) {
      throw new BusinessException(409, "该文件已完成上传，不能重复上传");
    }
  }

  private void appendFilters(StringBuilder where, List<Object> args,
                             String keyword, String category, String status) {
    if (keyword != null && !keyword.isBlank()) {
      where.append(" and (f.original_name like ? or coalesce(f.description,'') like ? or coalesce(f.category,'') like ?)");
      String pattern = "%" + keyword.trim() + "%";
      args.add(pattern);
      args.add(pattern);
      args.add(pattern);
    }
    if (category != null && !category.isBlank()) {
      where.append(" and f.category=?");
      args.add(category.trim());
    }
    if (status != null && !status.isBlank()) {
      String target = status.toUpperCase(Locale.ROOT);
      if (!FILE_STATUSES.contains(target)) throw new BusinessException(400, "文件状态无效");
      where.append(" and f.status=?");
      args.add(target);
    }
  }

  private void decorate(List<Map<String, Object>> rows) {
    for (var row : rows) {
      row.put("previewable", DocumentConversionService.previewable(String.valueOf(row.get("original_name"))));
    }
  }

  private Set<String> validateScopes(List<ScopeInput> scopes, boolean required) {
    if (scopes == null || scopes.isEmpty()) {
      if (required) throw new BusinessException(400, "请至少配置一个可见范围");
      return Set.of();
    }
    var normalized = new LinkedHashSet<String>();
    for (var scope : scopes) {
      if (scope == null || scope.type() == null) throw new BusinessException(400, "可见范围配置无效");
      String type = scope.type().trim().toUpperCase(Locale.ROOT);
      if (!SCOPE_TYPES.contains(type)) throw new BusinessException(400, "不支持的可见范围类型：" + type);
      String value;
      if ("ALL".equals(type)) {
        value = "*";
      } else if ("ROLE".equals(type)) {
        value = scope.value() == null ? "" : scope.value().trim().toUpperCase(Locale.ROOT);
        if (!PermissionService.KNOWN_ROLES.contains(value)) {
          throw new BusinessException(400, "可见角色无效：" + value);
        }
      } else {
        value = scope.value() == null ? "" : scope.value().trim();
        if (!value.matches("\\d+")) throw new BusinessException(400, "可见范围对象 ID 无效");
      }
      normalized.add(type + "|" + value);
    }
    if (normalized.stream().anyMatch(item -> item.startsWith("ALL|"))) {
      return Set.of("ALL|*");
    }
    return normalized;
  }

  private void saveScopes(Long fileId, Set<String> scopes) {
    // 只重建当前支持的范围；历史 CLASS、CLASS_POSITION 行保持原样，避免破坏旧文件数据。
    db.update("delete from managed_file_scope where file_id=? and scope_type in (" + SUPPORTED_SCOPE_TYPES + ")", fileId);
    for (String item : scopes) {
      String[] parts = item.split("\\|", 2);
      db.update("insert into managed_file_scope(file_id,scope_type,scope_value) values(?,?,?)",
          fileId, parts[0], parts[1]);
    }
  }

  private record ScopeClause(String sql, List<Object> args) {}

  private ScopeClause visibleScopeClause(CurrentUser user) {
    var sql = new StringBuilder("(s.scope_type='ALL'");
    var args = new ArrayList<Object>();
    sql.append(" or (s.scope_type='ROLE' and s.scope_value=?)");
    args.add(user.role());
    var employee = employeeOf(user.id());
    if (employee != null) {
      appendScope(sql, args, "EMPLOYEE", employee.get("id"));
      appendScope(sql, args, "BATCH", employee.get("batch_id"));
      appendScope(sql, args, "BUSINESS_UNIT", employee.get("business_unit_id"));
      appendScope(sql, args, "STATION", employee.get("station_id"));
    }
    sql.append(")");
    return new ScopeClause(sql.toString(), args);
  }

  private void appendScope(StringBuilder sql, List<Object> args, String type, Object value) {
    if (value == null) return;
    sql.append(" or (s.scope_type=? and s.scope_value=?)");
    args.add(type);
    args.add(String.valueOf(value));
  }

  private Map<String, Object> employeeOf(Long userId) {
    var rows = db.queryForList("""
        select id,batch_id,business_unit_id,station_id
        from employee where user_id=?
        """, userId);
    return rows.isEmpty() ? null : rows.get(0);
  }

  private String requireName(String originalName) {
    if (originalName == null || originalName.isBlank() || originalName.length() > 255) {
      throw new BusinessException(400, "文件名无效或过长");
    }
    return originalName.trim();
  }

  private boolean asBoolean(Object value) {
    if (value instanceof Boolean bool) return bool;
    return value instanceof Number number && number.intValue() != 0;
  }

  private String trimToNull(String value) {
    if (value == null) return null;
    String trimmed = value.trim();
    return trimmed.isEmpty() ? null : trimmed;
  }

  private Long lastId() {
    return db.queryForObject("select last_insert_id()", Long.class);
  }
}
