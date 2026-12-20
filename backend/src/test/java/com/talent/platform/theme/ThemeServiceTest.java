package com.talent.platform.theme;

import com.talent.platform.common.BusinessException;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class ThemeServiceTest {
  private final JdbcTemplate db = mock(JdbcTemplate.class);
  private final ThemeService service = new ThemeService(db);

  @Test void defaultsToChristmasWhenNothingStored() {
    when(db.queryForList(anyString(), any(Object[].class))).thenReturn(List.of());
    var state = service.state(LocalDateTime.of(2026, 12, 20, 10, 0));
    assertThat(state.theme()).isEqualTo(ThemeService.CHRISTMAS);
    assertThat(state.requestedTheme()).isEqualTo(ThemeService.CHRISTMAS);
    assertThat(state.expiresAt()).isEqualTo("2026-12-25T23:59:59+08:00");
    assertThat(state.expired()).isFalse();
  }

  @Test void defaultChristmasExpiresForEveryoneWithoutSettings() {
    when(db.queryForList(anyString(), any(Object[].class))).thenReturn(List.of());
    var state = service.state(LocalDateTime.of(2026, 12, 26, 0, 0, 0));
    assertThat(state.theme()).isEqualTo(ThemeService.CLASSIC);
    assertThat(state.requestedTheme()).isEqualTo(ThemeService.CHRISTMAS);
    assertThat(state.expired()).isTrue();
  }

  @Test void christmasStaysActiveBeforeExpiry() {
    stored("CHRISTMAS", "2026-12-25 23:59:59");
    var state = service.state(LocalDateTime.of(2026, 12, 25, 23, 59, 58));
    assertThat(state.theme()).isEqualTo(ThemeService.CHRISTMAS);
    assertThat(state.expired()).isFalse();
    assertThat(state.expiresAt()).isEqualTo("2026-12-25T23:59:59+08:00");
  }

  @Test void expiredChristmasFallsBackToClassicForEveryone() {
    stored("CHRISTMAS", "2026-12-25 23:59:59");
    var state = service.state(LocalDateTime.of(2026, 12, 26, 0, 0, 0));
    assertThat(state.theme()).isEqualTo(ThemeService.CLASSIC);
    assertThat(state.requestedTheme()).isEqualTo(ThemeService.CHRISTMAS);
    assertThat(state.expired()).isTrue();
  }

  @Test void enablingChristmasStoresChosenExpiry() {
    stored("CHRISTMAS", "2026-12-31 23:59:59");
    var state = service.update("CHRISTMAS", LocalDateTime.of(2026, 12, 31, 23, 59, 59), 9L);
    verify(db).update(startsWith("insert into app_setting"), eq("theme.holiday.active"), eq("CHRISTMAS"), eq(9L));
    verify(db).update(startsWith("insert into app_setting"), eq("theme.holiday.christmas.expires_at"), eq("2026-12-31 23:59:59"), eq(9L));
    assertThat(state.theme()).isEqualTo(ThemeService.CHRISTMAS);
    assertThat(state.expiresAt()).isEqualTo("2026-12-31T23:59:59+08:00");
  }

  @Test void enablingChristmasWithoutExpiryUsesStoredOrDefaultDeadline() {
    when(db.queryForList(anyString(), any(Object[].class))).thenReturn(List.of());
    service.update("CHRISTMAS", null, 9L);
    verify(db).update(startsWith("insert into app_setting"), eq("theme.holiday.christmas.expires_at"),
        eq(ThemeService.DEFAULT_CHRISTMAS_EXPIRES_AT.format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"))), eq(9L));
  }

  @Test void rejectsExpiryThatIsNotInTheFuture() {
    stored("CLASSIC", "2026-12-25 23:59:59");
    assertThatThrownBy(() -> service.update("CHRISTMAS", LocalDateTime.of(2020, 1, 1, 0, 0), 9L))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("失效时间必须晚于当前时间");
  }

  @Test void rejectsUnknownTheme() {
    assertThatThrownBy(() -> service.update("HALLOWEEN", null, 9L))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("未知主题");
    verifyNoInteractions(db);
  }

  @Test void switchingBackToClassicOnlyUpdatesActiveTheme() {
    stored("CLASSIC", "2026-12-25 23:59:59");
    var state = service.update("CLASSIC", null, 9L);
    verify(db, times(1)).update(anyString(), any(), any(), any());
    verify(db).update(startsWith("insert into app_setting"), eq("theme.holiday.active"), eq("CLASSIC"), eq(9L));
    assertThat(state.theme()).isEqualTo(ThemeService.CLASSIC);
    assertThat(state.expiresAt()).isEqualTo("2026-12-25T23:59:59+08:00");
  }

  private void stored(String theme, String expiresAt) {
    when(db.queryForList(anyString(), any(Object[].class))).thenReturn(List.of(
        Map.of("setting_key", "theme.holiday.active", "setting_value", theme),
        Map.of("setting_key", "theme.holiday.christmas.expires_at", "setting_value", expiresAt)));
  }
}
