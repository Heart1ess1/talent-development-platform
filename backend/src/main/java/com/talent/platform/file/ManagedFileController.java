package com.talent.platform.file;

import com.talent.platform.common.ApiResponse;
import com.talent.platform.common.PageResult;
import com.talent.platform.security.PermissionService;
import com.talent.platform.security.Permissions;
import com.talent.platform.storage.UploadTicketService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/managed-files")
public class ManagedFileController {
  private final ManagedFileService files;
  private final ManagedFilePreviewService preview;
  private final PermissionService permissions;

  public ManagedFileController(ManagedFileService files, ManagedFilePreviewService preview,
                               PermissionService permissions) {
    this.files = files;
    this.preview = preview;
    this.permissions = permissions;
  }

  public record CreateRequest(
      @NotBlank @Size(max = 255) String originalName,
      @Size(max = 128) String contentType,
      @Min(1) long size,
      @Size(max = 64) String category,
      @Size(max = 1000) String description,
      Boolean requiresApproval,
      List<ManagedFileService.ScopeInput> scopes) {}

  public record UpdateRequest(
      @Size(max = 64) String category,
      @Size(max = 1000) String description,
      Boolean requiresApproval,
      List<ManagedFileService.ScopeInput> scopes) {}

  public record StatusRequest(@NotBlank String status) {}

  public record DirectUploadRequest(
      @NotBlank @Size(max = 255) String originalName,
      @Size(max = 128) String contentType,
      @Min(1) long size) {}

  @GetMapping
  public ApiResponse<PageResult<Map<String, Object>>> list(
      @RequestParam(required = false) String keyword,
      @RequestParam(required = false) String category,
      @RequestParam(required = false) String status,
      @RequestParam(defaultValue = "1") int page,
      @RequestParam(defaultValue = "20") int size) {
    permissions.require(Permissions.FILE_MANAGE);
    return ApiResponse.ok(files.manageList(keyword, category, status, page, size));
  }

  @GetMapping("/summary")
  public ApiResponse<Map<String, Object>> summary() {
    permissions.require(Permissions.FILE_MANAGE);
    return ApiResponse.ok(files.summary());
  }

  @PostMapping
  public ApiResponse<Long> create(@Valid @RequestBody CreateRequest request) {
    permissions.require(Permissions.FILE_MANAGE);
    return ApiResponse.ok(files.createDraft(new ManagedFileService.MetadataRequest(
        request.originalName(), request.contentType(), request.size(),
        request.category(), request.description(), request.requiresApproval(), request.scopes())));
  }

  @PostMapping("/{id}/content")
  public ApiResponse<Void> uploadContent(@PathVariable Long id, @RequestParam MultipartFile file) {
    permissions.require(Permissions.FILE_MANAGE);
    files.uploadContent(id, file);
    return ApiResponse.ok(null);
  }

  @PostMapping("/{id}/upload-ticket")
  public ApiResponse<UploadTicketService.UploadTicket> uploadTicket(
      @PathVariable Long id, @Valid @RequestBody DirectUploadRequest request) {
    permissions.require(Permissions.FILE_MANAGE);
    return ApiResponse.ok(files.issueUploadTicket(id, new ManagedFileService.DirectUploadRequest(
        request.originalName(), request.contentType(), request.size())));
  }

  @PostMapping("/{id}/upload-complete/{ticketId}")
  public ApiResponse<Void> uploadComplete(@PathVariable Long id, @PathVariable UUID ticketId) {
    permissions.require(Permissions.FILE_MANAGE);
    files.completeDirectUpload(id, ticketId);
    return ApiResponse.ok(null);
  }

  @GetMapping("/{id}")
  public ApiResponse<Map<String, Object>> detail(@PathVariable Long id) {
    permissions.require(Permissions.FILE_MANAGE);
    return ApiResponse.ok(files.detail(id));
  }

  @PutMapping("/{id}")
  public ApiResponse<Void> update(@PathVariable Long id, @Valid @RequestBody UpdateRequest request) {
    permissions.require(Permissions.FILE_MANAGE);
    files.update(id, new ManagedFileService.UpdateRequest(
        request.category(), request.description(), request.requiresApproval(), request.scopes()));
    return ApiResponse.ok(null);
  }

  @PutMapping("/{id}/status")
  public ApiResponse<Void> updateStatus(@PathVariable Long id, @Valid @RequestBody StatusRequest request) {
    permissions.require(Permissions.FILE_MANAGE);
    files.updateStatus(id, request.status());
    return ApiResponse.ok(null);
  }

  @DeleteMapping("/{id}")
  public ApiResponse<Void> archive(@PathVariable Long id) {
    permissions.require(Permissions.FILE_MANAGE);
    files.archive(id);
    return ApiResponse.ok(null);
  }

  @GetMapping("/available")
  public ApiResponse<PageResult<Map<String, Object>>> available(
      @RequestParam(required = false) String keyword,
      @RequestParam(defaultValue = "1") int page,
      @RequestParam(defaultValue = "20") int size) {
    permissions.require(Permissions.FILE_VIEW);
    return ApiResponse.ok(files.available(keyword, page, size));
  }

  @GetMapping("/{id}/preview/info")
  public ApiResponse<Map<String, Object>> previewInfo(@PathVariable Long id) {
    permissions.require(Permissions.FILE_VIEW);
    return ApiResponse.ok(preview.info(id));
  }

  @GetMapping("/{id}/preview/pages/{pageNumber}")
  public ResponseEntity<byte[]> previewPage(@PathVariable Long id, @PathVariable int pageNumber) {
    permissions.require(Permissions.FILE_VIEW);
    return ResponseEntity.ok()
        .contentType(MediaType.IMAGE_PNG)
        .cacheControl(CacheControl.noStore())
        .header(HttpHeaders.PRAGMA, "no-cache")
        .header("X-Content-Type-Options", "nosniff")
        .header(HttpHeaders.CONTENT_DISPOSITION, "inline")
        .body(preview.page(id, pageNumber));
  }
}
