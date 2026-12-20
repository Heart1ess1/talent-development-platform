package com.talent.platform.theme;

import com.talent.platform.common.ApiResponse;
import com.talent.platform.common.BusinessException;
import com.talent.platform.security.AuditService;
import com.talent.platform.security.PermissionService;
import com.talent.platform.security.Permissions;
import com.talent.platform.security.SecurityUtils;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.util.LinkedHashMap;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/theme")
public class ThemeController {
  private final ThemeService themes;
  private final PermissionService permissions;
  private final AuditService audit;

  public ThemeController(ThemeService themes, PermissionService permissions, AuditService audit) {
    this.themes = themes;
    this.permissions = permissions;
    this.audit = audit;
  }

  public record ThemeRequest(@NotBlank String theme, String expiresAt) {}

  /** 登录页也要跟随节日皮肤，因此读取主题对未登录访问开放，只返回展示所需信息。 */
  @GetMapping
  public ApiResponse<ThemeService.ThemeState> get() {
    return ApiResponse.ok(themes.current());
  }

  @PutMapping
  public ApiResponse<ThemeService.ThemeState> update(@Valid @RequestBody ThemeRequest request) {
    permissions.require(Permissions.THEME_MANAGE);
    var before = themes.current();
    var after = themes.update(request.theme(), parse(request.expiresAt()), SecurityUtils.current().id());
    Map<String, Object> previous = new LinkedHashMap<>();
    previous.put("theme", before.requestedTheme());
    previous.put("expiresAt", before.expiresAt());
    Map<String, Object> current = new LinkedHashMap<>();
    current.put("theme", after.requestedTheme());
    current.put("expiresAt", after.expiresAt());
    audit.log("UPDATE_HOLIDAY_THEME", "APP_SETTING", null, previous, current);
    return ApiResponse.ok(after);
  }

  private LocalDateTime parse(String value) {
    if (value == null || value.isBlank()) return null;
    try {
      return LocalDateTime.parse(value.trim());
    } catch (DateTimeParseException e) {
      throw new BusinessException(400, "失效时间格式不正确");
    }
  }
}
