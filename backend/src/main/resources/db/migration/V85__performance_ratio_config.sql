-- 绩效等级（A/B/C）比例配置：按周期类型各一套全局默认，并允许按批次覆盖。
-- talent_batch_id = 0 表示该周期类型的全局默认（避免用 NULL 时唯一键失效，MySQL 唯一索引把多个 NULL 视为互不相同）。
-- 只影响「之后新建的结算组」：已存在的组继续用自身 ratio_a/b/c，已发布期间以 distribution_snapshot 为准。
-- 本表不写种子数据，取不到配置时代码兜底 20/70/10（与历史行为一致）。
CREATE TABLE IF NOT EXISTS performance_ratio_config (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  period_type VARCHAR(16) NOT NULL COMMENT '周期类型：MONTH/QUARTER',
  talent_batch_id BIGINT NOT NULL DEFAULT 0 COMMENT '培养批次 id，0 表示周期类型全局默认',
  ratio_a DECIMAL(5,2) NOT NULL COMMENT 'A 档比例（%）',
  ratio_b DECIMAL(5,2) NOT NULL COMMENT 'B 档比例（%）',
  ratio_c DECIMAL(5,2) NOT NULL COMMENT 'C 档比例（%）',
  updated_by BIGINT NULL COMMENT '最后修改人（sys_user.id）',
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '最后修改时间',
  UNIQUE KEY uk_performance_ratio_config(period_type,talent_batch_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='绩效等级比例配置（周期类型全局默认 + 批次覆盖）';
