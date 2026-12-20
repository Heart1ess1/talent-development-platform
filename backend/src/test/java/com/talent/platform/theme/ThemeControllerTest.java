package com.talent.platform.theme;

import com.talent.platform.common.BusinessException;
import com.talent.platform.security.AuditService;
import com.talent.platform.security.CurrentUser;
import com.talent.platform.security.PermissionService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class ThemeControllerTest {
  private final PermissionService permissionService = new PermissionService(mock(JdbcTemplate.class));
  private final ThemeService themeService = mock(ThemeService.class);
  private final AuditService audit = mock(AuditService.class);
  private final ThemeController controller = new ThemeController(themeService, permissionService, audit);

  @AfterEach void clear() {
    SecurityContextHolder.clearContext();
  }

  @Test void holidayThemeCanBeReadWithoutLogin() {
    var state = new ThemeService.ThemeState("CLASSIC", "CLASSIC", null, false, "2026-12-25T23:59:59+08:00");
    when(themeService.current()).thenReturn(state);
    assertThat(controller.get().data()).isEqualTo(state);
  }

  @Test void superAdminCanSwitchHolidayTheme() {
    authenticate("SUPER_ADMIN");
    var state = new ThemeService.ThemeState("CHRISTMAS", "CHRISTMAS", "2026-12-25T23:59:59+08:00", false,
        "2026-12-25T23:59:59+08:00");
    when(themeService.current()).thenReturn(state);
    when(themeService.update("CHRISTMAS", LocalDateTime.of(2026, 12, 25, 23, 59, 59), 7L)).thenReturn(state);
    var result = controller.update(new ThemeController.ThemeRequest("CHRISTMAS", "2026-12-25T23:59:59"));
    assertThat(result.data()).isEqualTo(state);
    verify(audit).log(eq("UPDATE_HOLIDAY_THEME"), eq("APP_SETTING"), isNull(), any(), any());
  }

  @Test void otherRolesCannotSwitchHolidayTheme() {
    authenticate("ADMIN");
    assertThatThrownBy(() -> controller.update(new ThemeController.ThemeRequest("CHRISTMAS", "2026-12-25T23:59:59")))
        .isInstanceOf(AccessDeniedException.class);
    verifyNoInteractions(themeService);
  }

  @Test void rejectsBrokenExpiryFormat() {
    authenticate("SUPER_ADMIN");
    assertThatThrownBy(() -> controller.update(new ThemeController.ThemeRequest("CHRISTMAS", "2026/12/25")))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("失效时间格式不正确");
    verify(themeService, never()).update(any(), any(), any());
  }

  private void authenticate(String role) {
    var user = new CurrentUser(7L, "u", "U", role, false, 1, permissionService.permissions(role), "ALL", null);
    SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(user, null, List.of()));
  }
}
