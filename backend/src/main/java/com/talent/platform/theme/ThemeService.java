package com.talent.platform.theme;

import com.talent.platform.common.BusinessException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.DateTimeException;
import java.time.LocalDateTime;
import java.time.ZoneId;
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
  private static final Logger log = LoggerFactory.getLogger(ThemeService.class);
  /** 配置缺失或无法解析时的内置兜底，仅在启动日志里提示，不阻断服务启动。 */
  private static final LocalDateTime BUILTIN_DEFAULT = LocalDateTime.of(2026, 12, 25, 23, 59, 59);
  private static final DateTimeFormatter STORE_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
  private static final String KEY_ACTIVE = "theme.holiday.active";
  private static final String KEY_EXPIRES_AT = "theme.holiday.christmas.expires_at";

  private final JdbcTemplate db;
  /** 默认失效时间由配置 app.holiday-theme.default-expires-at 提供，代码里不再散落硬编码日期。 */
  private final LocalDateTime defaultChristmasExpiresAt;

  public ThemeService(JdbcTemplate db,
      @Value("${app.holiday-theme.default-expires-at:2026-12-25T23:59:59}") String defaultExpiresAt) {
    this.db = db;
    this.defaultChristmasExpiresAt = parseConfig(defaultExpiresAt);
  }

  /** theme=实际生效主题；requestedTheme=库里保存的主题（可能已到期）；defaultExpiresAt=配置提供的默认失效时间。 */
  public record ThemeState(String theme, String requestedTheme, String expiresAt, boolean expired,
      String defaultExpiresAt) {}

  public ThemeState current() {
    return state(LocalDateTime.now(ZONE));
  }

  ThemeState state(LocalDateTime now) {
    var settings = settings();
    String requested = normalize(settings.get(KEY_ACTIVE));
    LocalDateTime expiresAt = effectiveExpiry(parseStored(settings.get(KEY_EXPIRES_AT)));
    boolean expired = CHRISTMAS.equals(requested) && !now.isBefore(expiresAt);
    String theme = CHRISTMAS.equals(requested) && !expired ? CHRISTMAS : CLASSIC;
    return new ThemeState(theme, requested, iso(expiresAt), expired, iso(defaultChristmasExpiresAt));
  }

  /** 超管切换主题：启用圣诞皮肤必须带一个晚于当前时间的有效期；不传则沿用上次的有效期或默认值。 */
  @Transactional
  public ThemeState update(String theme, LocalDateTime expiresAt, Long operator) {
    return update(theme, expiresAt, operator, LocalDateTime.now(ZONE));
  }

  /** 抽出显式 now 便于单测固定时钟，同时避免一次切换重复查询设置表。 */
  ThemeState update(String theme, LocalDateTime expiresAt, Long operator, LocalDateTime now) {
    String target = theme == null ? "" : theme.trim().toUpperCase(Locale.ROOT);
    if (!CLASSIC.equals(target) && !CHRISTMAS.equals(target)) throw new BusinessException(400, "未知主题");
    var settings = settings();
    LocalDateTime storedExpiry = parseStored(settings.get(KEY_EXPIRES_AT));
    LocalDateTime fallbackExpiry = effectiveExpiry(storedExpiry);
    if (CLASSIC.equals(target)) {
      save(KEY_ACTIVE, CLASSIC, operator);
      return new ThemeState(CLASSIC, CLASSIC, iso(fallbackExpiry), false, iso(defaultChristmasExpiresAt));
    }
    LocalDateTime expiry;
    if (expiresAt != null) {
      expiry = expiresAt.withNano(0);
    } else if (storedExpiry != null && storedExpiry.isAfter(now)) {
      // 复用已保存且仍有效的有效期；已过期的旧值不再当作可用兜底，改用默认窗口。
      expiry = storedExpiry;
    } else {
      expiry = defaultChristmasExpiresAt;
    }
    if (!expiry.isAfter(now)) throw new BusinessException(400, "圣诞皮肤失效时间必须晚于当前时间，请重新选择");
    save(KEY_ACTIVE, CHRISTMAS, operator);
    save(KEY_EXPIRES_AT, expiry.format(STORE_FORMAT), operator);
    return new ThemeState(CHRISTMAS, CHRISTMAS, iso(expiry), false, iso(defaultChristmasExpiresAt));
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
    // MySQL 8.4 起 VALUES() 已弃用，使用行别名写法。
    db.update("insert into app_setting(setting_key,setting_value,updated_by) values(?,?,?) as new "
        + "on duplicate key update setting_value=new.setting_value,updated_by=new.updated_by", key, value, operator);
  }

  /** 未写入过任何设置时按默认皮肤处理：圣诞限时，默认有效期来自配置。 */
  private static String normalize(String value) {
    return value == null || value.isBlank() ? CHRISTMAS : value.trim().toUpperCase(Locale.ROOT);
  }

  private LocalDateTime effectiveExpiry(LocalDateTime stored) {
    return stored == null ? defaultChristmasExpiresAt : stored;
  }

  /** 统一用 Asia/Shanghai 输出，避免固定 +08:00 与声明的时区不一致。 */
  private static String iso(LocalDateTime value) {
    return value == null ? null : value.atZone(ZONE).format(DateTimeFormatter.ISO_OFFSET_DATE_TIME);
  }

  /** 配置项支持 ISO 本地时间与 yyyy-MM-dd HH:mm:ss；为空或无法解析时记录 ERROR 日志并回落到内置默认，不阻断启动。 */
  private static LocalDateTime parseConfig(String value) {
    LocalDateTime parsed = tryParseConfig(value);
    if (parsed != null) return parsed;
    log.error("app.holiday-theme.default-expires-at 无法解析（原始值：{}），期望格式 yyyy-MM-ddTHH:mm:ss 或 yyyy-MM-dd HH:mm:ss；已回落到内置默认值 {}",
        value, BUILTIN_DEFAULT);
    return BUILTIN_DEFAULT;
  }

  private static LocalDateTime tryParseConfig(String value) {
    if (value == null || value.isBlank()) return null;
    String text = value.trim();
    try {
      return LocalDateTime.parse(text);
    } catch (DateTimeException ignored) {
      try {
        return LocalDateTime.parse(text, STORE_FORMAT);
      } catch (DateTimeException ignoredAgain) {
        return null;
      }
    }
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
