package com.talent.platform.file;

import com.talent.platform.common.ApiResponse;
import com.talent.platform.common.PageResult;
import com.talent.platform.security.PermissionService;
import com.talent.platform.security.Permissions;
import com.talent.platform.storage.FileStorageService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/managed-files")
public class FileDownloadController {
  private final FileDownloadService downloads;
  private final FileStorageService storage;
  private final PermissionService permissions;

  public FileDownloadController(FileDownloadService downloads, FileStorageService storage,
                                PermissionService permissions) {
    this.downloads = downloads;
    this.storage = storage;
    this.permissions = permissions;
  }

  public record RequestForm(@Size(max = 500) String reason) {}

  public record ReviewForm(@Size(max = 500) String comment) {}

  @PostMapping("/{fileId}/download-requests")
  public ApiResponse<Map<String, Object>> request(@PathVariable Long fileId,
                                                  @Valid @RequestBody(required = false) RequestForm form) {
    permissions.require(Permissions.FILE_VIEW);
    return ApiResponse.ok(downloads.createRequest(fileId, form == null ? null : form.reason()));
  }

  @GetMapping("/download-requests/mine")
  public ApiResponse<PageResult<Map<String, Object>>> mine(
      @RequestParam(required = false) String status,
      @RequestParam(defaultValue = "1") int page,
      @RequestParam(defaultValue = "20") int size) {
    permissions.require(Permissions.FILE_VIEW);
    return ApiResponse.ok(downloads.myRequests(status, page, size));
  }

  @PostMapping("/download-requests/{id}/token")
  public ApiResponse<Map<String, Object>> token(@PathVariable Long id) {
    permissions.require(Permissions.FILE_VIEW);
    return ApiResponse.ok(downloads.issueToken(id));
  }

  @PostMapping("/download-requests/{id}/cancel")
  public ApiResponse<Void> cancel(@PathVariable Long id) {
    permissions.require(Permissions.FILE_VIEW);
    downloads.cancel(id);
    return ApiResponse.ok(null);
  }

  @GetMapping("/download-requests")
  public ApiResponse<PageResult<Map<String, Object>>> approvalList(
      @RequestParam(required = false) String status,
      @RequestParam(defaultValue = "1") int page,
      @RequestParam(defaultValue = "20") int size) {
    permissions.require(Permissions.FILE_APPROVE);
    return ApiResponse.ok(downloads.approvalList(status, page, size));
  }

  @PostMapping("/download-requests/{id}/approve")
  public ApiResponse<Void> approve(@PathVariable Long id,
                                   @Valid @RequestBody(required = false) ReviewForm form) {
    permissions.require(Permissions.FILE_APPROVE);
    downloads.approve(id, form == null ? null : form.comment());
    return ApiResponse.ok(null);
  }

  @PostMapping("/download-requests/{id}/reject")
  public ApiResponse<Void> reject(@PathVariable Long id, @Valid @RequestBody ReviewForm form) {
    permissions.require(Permissions.FILE_APPROVE);
    downloads.reject(id, form.comment());
    return ApiResponse.ok(null);
  }

  /** 一次性下载链接：必须登录，且只能由申请本人消费。 */
  @GetMapping("/download/{token}")
  public ResponseEntity<Resource> download(@PathVariable String token) {
    permissions.require(Permissions.FILE_VIEW);
    var file = downloads.consume(token);
    String name = String.valueOf(file.get("original_name"));
    Object rawContentType = file.get("content_type");
    String contentType = rawContentType == null
        ? MediaType.APPLICATION_OCTET_STREAM_VALUE
        : String.valueOf(rawContentType);
    Resource resource = storage.load(String.valueOf(file.get("storage_key")));
    MediaType mediaType;
    try {
      mediaType = MediaType.parseMediaType(contentType);
    } catch (RuntimeException exception) {
      mediaType = MediaType.APPLICATION_OCTET_STREAM;
    }
    return ResponseEntity.ok()
        .contentType(mediaType)
        .header(HttpHeaders.CONTENT_DISPOSITION,
            "attachment; filename*=UTF-8''"
                + URLEncoder.encode(name, StandardCharsets.UTF_8).replace("+", "%20"))
        .cacheControl(CacheControl.noStore())
        .header(HttpHeaders.PRAGMA, "no-cache")
        .header("X-Content-Type-Options", "nosniff")
        .body(resource);
  }
}
