package com.talent.platform.file;

import com.talent.platform.common.BusinessException;
import com.talent.platform.security.AuditService;
import com.talent.platform.security.CurrentUser;
import com.talent.platform.security.Permissions;
import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class FileDownloadServiceTest {
  private JdbcTemplate db;
  private ManagedFileService files;
  private AuditService audit;
  private FileDownloadService service;

  @BeforeEach
  void setUp() {
    db = mock(JdbcTemplate.class);
    files = mock(ManagedFileService.class);
    audit = mock(AuditService.class);
    service = new FileDownloadService(db, files, audit, mock(HttpServletRequest.class));
    var user = new CurrentUser(
        7L, "employee", "张三", "EMPLOYEE", false, 1,
        Set.of(Permissions.FILE_VIEW), "SELF"
    );
    SecurityContextHolder.getContext().setAuthentication(
        new UsernamePasswordAuthenticationToken(user, null, List.of())
    );
    when(files.requireFile(10L)).thenReturn(new HashMap<>(Map.of(
        "id", 10L, "status", "ACTIVE", "original_name", "手册.pdf", "storage_key", "private/a.pdf")));
  }

  @AfterEach
  void clear() {
    SecurityContextHolder.clearContext();
  }

  @Test
  void consumesValidTokenOnce() {
    when(db.queryForList(anyString(), any(Object[].class)))
        .thenReturn(List.of(token(LocalDateTime.now().plusHours(1), null, null, 7L)));
    when(db.update(contains("update file_download_token set used_at"), any(Object[].class))).thenReturn(1);

    var result = service.consume("abc123");

    assertThat(result.get("original_name")).isEqualTo("手册.pdf");
    verify(db).update(contains("insert into file_download_log"), any(Object[].class));
  }

  @Test
  void rejectsAlreadyUsedToken() {
    when(db.queryForList(anyString(), any(Object[].class)))
        .thenReturn(List.of(token(LocalDateTime.now().plusHours(1), LocalDateTime.now(), null, 7L)));

    assertThatThrownBy(() -> service.consume("abc123"))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("失效");
    verify(db, never()).update(contains("update file_download_token set used_at"), any(Object[].class));
  }

  @Test
  void rejectsExpiredToken() {
    when(db.queryForList(anyString(), any(Object[].class)))
        .thenReturn(List.of(token(LocalDateTime.now().minusMinutes(1), null, null, 7L)));

    assertThatThrownBy(() -> service.consume("abc123"))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("失效");
  }

  @Test
  void rejectsTokenOfAnotherUser() {
    when(db.queryForList(anyString(), any(Object[].class)))
        .thenReturn(List.of(token(LocalDateTime.now().plusHours(1), null, null, 99L)));

    assertThatThrownBy(() -> service.consume("abc123"))
        .isInstanceOf(AccessDeniedException.class);
  }

  @Test
  void rejectsUnknownToken() {
    when(db.queryForList(anyString(), any(Object[].class))).thenReturn(List.of());

    assertThatThrownBy(() -> service.consume("abc123"))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("无效");
  }

  @Test
  void approveConflictsWhenRequestAlreadyProcessed() {
    when(db.queryForList(anyString(), any(Object[].class)))
        .thenReturn(List.of(request(5L, 10L, 7L, "PENDING")));
    when(db.update(contains("update file_download_request"), any(Object[].class))).thenReturn(0);

    assertThatThrownBy(() -> service.approve(5L, "同意"))
        .isInstanceOf(BusinessException.class)
        .hasMessage("该申请已被处理");
    verify(audit, never()).log(anyString(), anyString(), any(), any(), any());
  }

  @Test
  void issueTokenConflictsWhenConcurrentTokenExists() {
    when(db.queryForList(anyString(), any(Object[].class)))
        .thenReturn(List.of(request(5L, 10L, 7L, "APPROVED")));
    when(db.queryForObject(contains("select count(*) from file_download_token"),
        eq(Integer.class), any(Object[].class))).thenReturn(0);
    when(db.update(contains("update file_download_token set revoked_at"),
        any(Object[].class))).thenReturn(0);
    when(db.update(contains("insert into file_download_token"), any(Object[].class)))
        .thenThrow(new DuplicateKeyException("dup"));

    assertThatThrownBy(() -> service.issueToken(5L))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("冲突");
  }

  @Test
  void createRequestReusesExistingRequestWhenInsertConflicts() {
    when(files.requireVisible(10L)).thenReturn(new HashMap<>(Map.of(
        "id", 10L, "status", "ACTIVE", "requires_approval", true)));
    when(db.queryForList(contains("from file_download_request where active_key=?"),
        any(Object[].class)))
        .thenReturn(List.of(), List.of(request(5L, 10L, 7L, "PENDING")));
    when(db.update(contains("insert into file_download_request"), any(Object[].class)))
        .thenThrow(new DuplicateKeyException("dup"));

    var result = service.createRequest(10L, "查看资料");

    assertThat(result.get("id")).isEqualTo(5L);
    assertThat(result.get("status")).isEqualTo("PENDING");
    assertThat(result.get("reused")).isEqualTo(true);
    verify(audit, never()).log(anyString(), anyString(), any(), any(), any());
  }

  private Map<String, Object> request(Long id, Long fileId, Long requesterUserId, String status) {
    var row = new HashMap<String, Object>();
    row.put("id", id);
    row.put("file_id", fileId);
    row.put("requester_user_id", requesterUserId);
    row.put("status", status);
    return row;
  }

  private Map<String, Object> token(LocalDateTime expiresAt, LocalDateTime usedAt,
                                     LocalDateTime revokedAt, Long createdBy) {
    var row = new HashMap<String, Object>();
    row.put("id", "token-id");
    row.put("request_id", 20L);
    row.put("file_id", 10L);
    row.put("created_by", createdBy);
    row.put("used_at", usedAt);
    row.put("revoked_at", revokedAt);
    row.put("expires_at", Timestamp.valueOf(expiresAt));
    row.put("token_hash", sha256("abc123"));
    return row;
  }

  private String sha256(String value) {
    try {
      byte[] bytes = MessageDigest.getInstance("SHA-256")
          .digest(value.getBytes(StandardCharsets.UTF_8));
      var result = new StringBuilder(bytes.length * 2);
      for (byte current : bytes) result.append(String.format("%02x", current));
      return result.toString();
    } catch (Exception exception) {
      throw new IllegalStateException(exception);
    }
  }
}
