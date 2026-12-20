package com.talent.platform.theme;

import com.talent.platform.common.BusinessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.time.DateTimeException;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * 节日主题的全局设置：只读写 app_setting，不参与任何业务与算分逻辑。
 * 圣诞限时皮肤是默认皮肤，带失效时间；到期后对所有访问者自动回退经典皮肤。
 * 库内保留超管最后一次选择与有效期，便于查看与重新启用。
 */
@Service
public class ThemeService {
  public static final String CLASSIC = "CLASSIC";
  public static final String CHRISTMAS = "CHRISTMAS";
  public static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
  public static final LocalDateTime DEFAULT_CHRISTMAS_EXPIRES_AT = LocalDateTime.of(2026, 12, 25, 23, 59, 59);
  private static final ZoneOffset OFFSET = ZoneOffset.ofHours(8);
  private static final DateTimeFormatter STORE_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
  private static final String KEY_ACTIVE = "theme.holiday.active";
  private static final String KEY_EXPIRES_AT = "theme.holiday.christmas.expires_at";

  private final JdbcTemplate db;

  public ThemeService(JdbcTemplate db) {
    this.db = db;
  }

  /** theme=实际生效主题；requestedTheme=库里保存的主题（可能已到期）；expiresAt 为 +08:00 的 ISO 时间。 */
  public record ThemeState(String theme, String requestedTheme, String expiresAt, boolean expired) {}

  public ThemeState current() {
    return state(LocalDateTime.now(ZONE));
  }

  ThemeState state(LocalDateTime now) {
    var settings = settings();
    String requested = normalize(settings.get(KEY_ACTIVE));
    LocalDateTime storedExpiry = parseStored(settings.get(KEY_EXPIRES_AT));
    // 未设置过有效期时按默认失效时间判定，避免“圣诞皮肤永不失效”。
    LocalDateTime expiresAt = storedExpiry == null ? DEFAULT_CHRISTMAS_EXPIRES_AT : storedExpiry;
    boolean expired = CHRISTMAS.equals(requested) && !now.isBefore(expiresAt);
    String theme = CHRISTMAS.equals(requested) && !expired ? CHRISTMAS : CLASSIC;
    return new ThemeState(theme, requested, iso(expiresAt), expired);
  }

  /** 超管切换主题：启用圣诞皮肤必须带一个晚于当前时间的有效期；不传则沿用上次保存的有效期或默认值。 */
  public ThemeState update(String theme, LocalDateTime expiresAt, Long operator) {
    String target = normalize(theme);
    if (!CLASSIC.equals(target) && !CHRISTMAS.equals(target)) throw new BusinessException(400, "未知主题");
    LocalDateTime now = LocalDateTime.now(ZONE);
    if (CLASSIC.equals(target)) {
      save(KEY_ACTIVE, CLASSIC, operator);
      return state(now);
    }
    LocalDateTime expiry = expiresAt == null ? parseStored(settings().get(KEY_EXPIRES_AT)) : expiresAt.withNano(0);
    if (expiry == null) expiry = DEFAULT_CHRISTMAS_EXPIRES_AT;
    if (!expiry.isAfter(now)) throw new BusinessException(400, "圣诞皮肤失效时间必须晚于当前时间");
    save(KEY_ACTIVE, CHRISTMAS, operator);
    save(KEY_EXPIRES_AT, expiry.format(STORE_FORMAT), operator);
    return state(now);
  }

  private Map<String, String> settings() {
    var values = new HashMap<String, String>();
    for (var row : db.queryForList(
        "select setting_key,setting_value from app_setting where setting_key in (?,?)", KEY_ACTIVE, KEY_EXPIRES_AT)) {
      Object key = row.get("setting_key");
      Object value = row.get("setting_value");
      if (key != null && value != null) values.put(String.valueOf(key), String.valueOf(value));
    }
    return values;
  }

  private void save(String key, String value, Long operator) {
    db.update("insert into app_setting(setting_key,setting_value,updated_by) values(?,?,?) "
        + "on duplicate key update setting_value=values(setting_value),updated_by=values(updated_by)", key, value, operator);
  }

  /** 未写入过任何设置时按默认皮肤处理：圣诞限时，默认 2026-12-25 23:59:59 到期。 */
  private static String normalize(String value) {
    return value == null || value.isBlank() ? CHRISTMAS : value.trim().toUpperCase(Locale.ROOT);
  }

  private static String iso(LocalDateTime value) {
    return value == null ? null : value.atOffset(OFFSET).format(DateTimeFormatter.ISO_OFFSET_DATE_TIME);
  }

  /** 兼容存储格式 yyyy-MM-dd HH:mm:ss 与 ISO 本地时间；无法解析时按未设置处理。 */
  private static LocalDateTime parseStored(String value) {
    if (value == null || value.isBlank()) return null;
    String text = value.trim();
    try {
      return LocalDateTime.parse(text, STORE_FORMAT);
    } catch (DateTimeException ignored) {
      try {
        return LocalDateTime.parse(text);
      } catch (DateTimeException ignoredAgain) {
        return null;
      }
    }
  }
}
