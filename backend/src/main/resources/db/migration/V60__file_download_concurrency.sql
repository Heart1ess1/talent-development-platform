-- 文件下载申请与一次性链接的并发防护：
-- 1. 同一文件同一申请人只能有一条活跃申请（待审批或已通过且未消费），用唯一键兜底重复提交；
-- 2. 同一申请同一时刻只能存在一个未使用且未撤销的令牌，避免并发生成多个有效链接。
ALTER TABLE file_download_request
  ADD COLUMN active_key VARCHAR(128) NULL COMMENT '活跃申请唯一键：file_id:requester_user_id，处理完成后置空',
  ADD UNIQUE KEY uk_file_download_request_active(active_key);

-- 历史数据回填：每个文件+申请人按 MAX(id) 保留一条活跃申请参与去重，其余保持 NULL。
CREATE TEMPORARY TABLE tmp_file_request_active (
  id BIGINT PRIMARY KEY,
  active_key VARCHAR(128) NOT NULL
);

INSERT INTO tmp_file_request_active(id, active_key)
SELECT r.id, CONCAT(r.file_id, ':', r.requester_user_id)
FROM file_download_request r
JOIN (
  SELECT file_id, requester_user_id, MAX(id) AS keep_id
  FROM file_download_request c
  WHERE c.status IN ('PENDING', 'APPROVED')
    AND NOT EXISTS (
      SELECT 1 FROM file_download_token t WHERE t.request_id = c.id AND t.used_at IS NOT NULL
    )
  GROUP BY file_id, requester_user_id
) k ON k.keep_id = r.id;

UPDATE file_download_request f
JOIN tmp_file_request_active t ON t.id = f.id
SET f.active_key = t.active_key;

DROP TEMPORARY TABLE tmp_file_request_active;

-- 历史令牌去重：每个申请按 MAX(id) 保留一条未使用令牌，其余标记为已撤销。
CREATE TEMPORARY TABLE tmp_file_token_keep (
  request_id BIGINT PRIMARY KEY,
  keep_id CHAR(36) NOT NULL
);

INSERT INTO tmp_file_token_keep(request_id, keep_id)
SELECT request_id, MAX(id)
FROM file_download_token
WHERE used_at IS NULL AND revoked_at IS NULL
GROUP BY request_id;

UPDATE file_download_token t
JOIN tmp_file_token_keep k ON k.request_id = t.request_id
SET t.revoked_at = NOW()
WHERE t.used_at IS NULL AND t.revoked_at IS NULL AND t.id <> k.keep_id;

DROP TEMPORARY TABLE tmp_file_token_keep;

ALTER TABLE file_download_token
  ADD UNIQUE KEY uk_file_download_token_active (
    (CASE WHEN used_at IS NULL AND revoked_at IS NULL THEN request_id ELSE NULL END)
  );
