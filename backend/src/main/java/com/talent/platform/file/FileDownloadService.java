package com.talent.platform.file;

import com.talent.platform.common.BusinessException;
import com.talent.platform.common.PageResult;
import com.talent.platform.security.AuditService;
import com.talent.platform.security.SecurityUtils;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Service
public class FileDownloadService {
  private static final Set<String> REQUEST_STATUSES =
      Set.of("PENDING", "APPROVED", "REJECTED", "CANCELLED", "EXPIRED");
  private static final int TOKEN_VALID_DAYS = 1;

  private final JdbcTemplate db;
  private final ManagedFileService files;
  private final AuditService audit;
  private final HttpServletRequest http;

  public FileDownloadService(JdbcTemplate db, ManagedFileService files,
                             AuditService audit, HttpServletRequest http) {
    this.db = db;
    this.files = files;
    this.audit = audit;
    this.http = http;
  }

  public record DownloadRequestForm(String reason) {}

  /** 发起下载申请：免审批文件直接通过，其余进入待审批。 */
  @Transactional
  public Map<String, Object> createRequest(Long fileId, String reason) {
    var file = files.requireVisible(fileId);
    var user = SecurityUtils.current();
    String activeKey = fileId + ":" + user.id();
    var existing = db.queryForList(
        "select * from file_download_request where active_key=?", activeKey);
    if (!existing.isEmpty()) return reused(existing.get(0));
    boolean auto = !asBoolean(file.get("requires_approval"));
    String status = auto ? "APPROVED" : "PENDING";
    try {
      db.update("""
          insert into file_download_request(
            file_id,requester_user_id,employee_id,reason,status,auto_approved,reviewed_at,active_key
          ) values(?,?,?,?,?,?,?,?)
          """, fileId, user.id(), employeeId(user.id()), trimToNull(reason), status, auto,
          auto ? LocalDateTime.now() : null, activeKey);
    } catch (DuplicateKeyException duplicate) {
      // 并发提交撞上唯一键：加锁读当前已提交的最新行。普通快照读在 REPEATABLE READ 下
      // 可能看不到对方刚提交的数据，导致误报冲突。
      var rows = db.queryForList(
          "select * from file_download_request where active_key=? for update", activeKey);
      if (rows.isEmpty()) throw duplicate;
      return reused(rows.get(0));
    }
    Long id = db.queryForObject("select last_insert_id()", Long.class);
    audit.log("REQUEST_FILE_DOWNLOAD", "FILE_DOWNLOAD_REQUEST", id, null,
        Map.of("fileId", fileId, "status", status));
    return Map.of("id", id, "status", status, "reused", false);
  }

  private Map<String, Object> reused(Map<String, Object> row) {
    return Map.of("id", ((Number) row.get("id")).longValue(),
        "status", String.valueOf(row.get("status")), "reused", true);
  }

  public PageResult<Map<String, Object>> myRequests(String status, int page, int size) {
    var user = SecurityUtils.current();
    int safePage = Math.max(1, page);
    int safeSize = Math.min(100, Math.max(1, size));
    var where = new StringBuilder("""
         from file_download_request r
         join managed_file f on f.id=r.file_id
         left join sys_user u on u.id=r.reviewer_user_id
         where r.requester_user_id=?
        """.strip());
    var args = new ArrayList<Object>();
    args.add(user.id());
    appendStatus(where, args, status);
    Long total = db.queryForObject("select count(*)" + where, Long.class, args.toArray());
    var pageArgs = new ArrayList<>(args);
    pageArgs.add(safeSize);
    pageArgs.add((safePage - 1) * safeSize);
    var rows = db.queryForList("""
        select r.id,r.file_id,f.original_name file_name,f.size,f.requires_approval,
          r.reason,r.status,r.auto_approved,r.review_comment,r.created_at,r.reviewed_at,
          u.display_name reviewer_name,
          (select count(*) from file_download_token t where t.request_id=r.id and t.used_at is not null) downloaded_count
        """ + where + " order by r.id desc limit ? offset ?", pageArgs.toArray());
    return new PageResult<>(rows, total == null ? 0L : total, safePage, safeSize);
  }

  public PageResult<Map<String, Object>> approvalList(String status, int page, int size) {
    int safePage = Math.max(1, page);
    int safeSize = Math.min(100, Math.max(1, size));
    var where = new StringBuilder("""
         from file_download_request r
         join managed_file f on f.id=r.file_id
         join sys_user requester on requester.id=r.requester_user_id
         left join sys_user reviewer on reviewer.id=r.reviewer_user_id
         where 1=1
        """.strip());
    var args = new ArrayList<Object>();
    appendStatus(where, args, status);
    Long total = db.queryForObject("select count(*)" + where, Long.class, args.toArray());
    var pageArgs = new ArrayList<>(args);
    pageArgs.add(safeSize);
    pageArgs.add((safePage - 1) * safeSize);
    var rows = db.queryForList("""
        select r.id,r.file_id,f.original_name file_name,f.size,f.category,
          r.reason,r.status,r.auto_approved,r.review_comment,r.created_at,r.reviewed_at,
          requester.display_name requester_name,requester.username requester_username,
          reviewer.display_name reviewer_name
        """ + where + " order by r.id desc limit ? offset ?", pageArgs.toArray());
    return new PageResult<>(rows, total == null ? 0L : total, safePage, safeSize);
  }

  @Transactional
  public void approve(Long requestId, String comment) {
    var request = requireRequest(requestId);
    var user = SecurityUtils.current();
    int updated = db.update("""
        update file_download_request
        set status='APPROVED',reviewer_user_id=?,reviewed_at=now(),review_comment=?
        where id=? and status='PENDING'
        """, user.id(), trimToNull(comment), requestId);
    if (updated == 0) throw new BusinessException(409, "该申请已被处理");
    audit.log("APPROVE_FILE_DOWNLOAD", "FILE_DOWNLOAD_REQUEST", requestId, request, Map.of("status", "APPROVED"));
  }

  @Transactional
  public void reject(Long requestId, String comment) {
    if (comment == null || comment.isBlank()) throw new BusinessException(400, "驳回原因必填");
    var request = requireRequest(requestId);
    var user = SecurityUtils.current();
    int updated = db.update("""
        update file_download_request
        set status='REJECTED',active_key=null,reviewer_user_id=?,reviewed_at=now(),review_comment=?
        where id=? and status='PENDING'
        """, user.id(), comment.trim(), requestId);
    if (updated == 0) throw new BusinessException(409, "该申请已被处理");
    audit.log("REJECT_FILE_DOWNLOAD", "FILE_DOWNLOAD_REQUEST", requestId, request, Map.of("status", "REJECTED"));
  }

  @Transactional
  public void cancel(Long requestId) {
    var user = SecurityUtils.current();
    int updated = db.update("""
        update file_download_request set status='CANCELLED',active_key=null
        where id=? and requester_user_id=? and status='PENDING'
        """, requestId, user.id());
    if (updated == 0) throw new BusinessException(409, "该申请已处理，无法取消");
    audit.log("CANCEL_FILE_DOWNLOAD", "FILE_DOWNLOAD_REQUEST", requestId, null, Map.of("status", "CANCELLED"));
  }

  /** 审批通过后签发一次性链接，24 小时有效，同一申请只保留一个未使用令牌。 */
  @Transactional
  public Map<String, Object> issueToken(Long requestId) {
    var request = requireRequest(requestId);
    var user = SecurityUtils.current();
    if (((Number) request.get("requester_user_id")).longValue() != user.id()) {
      throw new AccessDeniedException("只能为自己的下载申请生成链接");
    }
    if (!"APPROVED".equals(String.valueOf(request.get("status")))) {
      throw new BusinessException(409, "下载申请尚未通过审批");
    }
    Integer used = db.queryForObject(
        "select count(*) from file_download_token where request_id=? and used_at is not null",
        Integer.class, requestId);
    if (used != null && used > 0) {
      throw new BusinessException(409, "该申请已完成下载，请重新发起下载申请");
    }
    var file = files.requireFile(((Number) request.get("file_id")).longValue());
    if (!"ACTIVE".equals(String.valueOf(file.get("status")))) {
      throw new BusinessException(404, "文件已下架，无法下载");
    }
    db.update("""
        update file_download_token set revoked_at=now()
        where request_id=? and used_at is null and revoked_at is null
        """, requestId);
    String raw = UUID.randomUUID().toString().replace("-", "");
    LocalDateTime expiresAt = LocalDateTime.now().plusDays(TOKEN_VALID_DAYS);
    try {
      db.update("""
          insert into file_download_token(
            id,request_id,file_id,token_hash,expires_at,created_by
          ) values(?,?,?,?,?,?)
          """, UUID.randomUUID().toString(), requestId, file.get("id"), hash(raw), expiresAt, user.id());
    } catch (DuplicateKeyException duplicate) {
      // 活跃令牌唯一键兜底并发签发：另一方已生成有效链接时直接返回冲突，避免两个有效令牌。
      throw new BusinessException(409, "下载链接生成冲突，请稍后重试");
    }
    audit.log("ISSUE_FILE_DOWNLOAD_TOKEN", "FILE_DOWNLOAD_REQUEST", requestId, null,
        Map.of("expiresAt", expiresAt.toString()));
    return Map.of(
        "token", raw,
        "url", "/files/download/" + raw,
        "expiresAt", expiresAt.toString());
  }

  /** 登录用户打开链接时消费令牌，返回文件行；调用方负责流式输出。 */
  @Transactional
  public Map<String, Object> consume(String rawToken) {
    String tokenHash = hash(rawToken);
    var rows = db.queryForList("select * from file_download_token where token_hash=?", tokenHash);
    if (rows.isEmpty()) throw new BusinessException(410, "下载链接无效或已失效");
    var token = rows.get(0);
    var user = SecurityUtils.current();
    if (((Number) token.get("created_by")).longValue() != user.id()) {
      throw new AccessDeniedException("该下载链接不属于当前账号");
    }
    Object usedAt = token.get("used_at");
    Object revokedAt = token.get("revoked_at");
    LocalDateTime expiresAt = asDateTime(token.get("expires_at"));
    if (usedAt != null || revokedAt != null || LocalDateTime.now().isAfter(expiresAt)) {
      throw new BusinessException(410, "下载链接已失效或已被使用");
    }
    int consumed = db.update("""
        update file_download_token set used_at=now()
        where id=? and used_at is null and revoked_at is null and expires_at>now()
        """, String.valueOf(token.get("id")));
    if (consumed == 0) throw new BusinessException(410, "下载链接已失效或已被使用");
    // 申请已消费，释放活跃唯一键，允许申请人为同一文件重新发起下载申请。
    db.update("update file_download_request set active_key=null where id=?", token.get("request_id"));

    var file = files.requireFile(((Number) token.get("file_id")).longValue());
    if (!"ACTIVE".equals(String.valueOf(file.get("status")))) {
      throw new BusinessException(404, "文件已下架，无法下载");
    }
    db.update("""
        insert into file_download_log(
          token_id,file_id,request_id,downloader_user_id,client_ip,user_agent,transfer
        ) values(?,?,?,?,?,?,?)
        """, String.valueOf(token.get("id")), file.get("id"), token.get("request_id"), user.id(),
        clientIp(), trimToNull(http.getHeader("User-Agent")), "SERVER");
    audit.log("DOWNLOAD_MANAGED_FILE", "MANAGED_FILE", file.get("id"), null,
        Map.of("requestId", token.get("request_id")));
    var result = new LinkedHashMap<>(file);
    result.put("requestId", token.get("request_id"));
    result.put("tokenId", token.get("id"));
    return result;
  }

  private Map<String, Object> requireRequest(Long requestId) {
    var rows = db.queryForList("select * from file_download_request where id=?", requestId);
    if (rows.isEmpty()) throw new BusinessException(404, "下载申请不存在");
    return new LinkedHashMap<>(rows.get(0));
  }

  private void appendStatus(StringBuilder where, List<Object> args, String status) {
    if (status == null || status.isBlank()) return;
    String target = status.toUpperCase(Locale.ROOT);
    if (!REQUEST_STATUSES.contains(target)) throw new BusinessException(400, "申请状态无效");
    where.append(" and r.status=?");
    args.add(target);
  }

  private Long employeeId(Long userId) {
    var ids = db.queryForList("select id from employee where user_id=?", Long.class, userId);
    return ids.isEmpty() ? null : ids.get(0);
  }

  private String clientIp() {
    String forwarded = http.getHeader("X-Forwarded-For");
    if (forwarded != null && !forwarded.isBlank()) {
      return forwarded.split(",")[0].trim();
    }
    return http.getRemoteAddr();
  }

  private String hash(String value) {
    try {
      byte[] bytes = MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
      var result = new StringBuilder(bytes.length * 2);
      for (byte current : bytes) result.append(String.format("%02x", current));
      return result.toString();
    } catch (NoSuchAlgorithmException exception) {
      throw new IllegalStateException(exception);
    }
  }

  private LocalDateTime asDateTime(Object value) {
    if (value instanceof LocalDateTime dateTime) return dateTime;
    if (value instanceof java.sql.Timestamp timestamp) return timestamp.toLocalDateTime();
    if (value instanceof java.util.Date date) return new java.sql.Timestamp(date.getTime()).toLocalDateTime();
    throw new BusinessException(500, "令牌过期时间数据异常");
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
}
