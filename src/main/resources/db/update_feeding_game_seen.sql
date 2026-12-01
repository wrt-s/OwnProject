-- 喂食互动：为 feeding_game_record 增加已读/已消费时间 seen_at，同一口喂食只提示一次（可重复执行）。
-- 目标库：love_app
-- 本脚本不要在未确认的环境下对线上直接执行。
USE love_app;

SET @db := DATABASE();

SET @exists := (
  SELECT COUNT(*) FROM information_schema.COLUMNS
  WHERE TABLE_SCHEMA = @db AND TABLE_NAME = 'feeding_game_record' AND COLUMN_NAME = 'seen_at'
);

-- 仅在首次加列时回填历史记录为已读，避免以后重复执行时把新的未读一口也标掉。
SET @sql := IF(@exists = 0,
  'ALTER TABLE `feeding_game_record` ADD COLUMN `seen_at` DATETIME NULL DEFAULT NULL COMMENT ''被喂方已读/已消费时间（Asia/Shanghai），空表示尚未提示'' AFTER `created_at`',
  'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @sql := IF(@exists = 0,
  'UPDATE `feeding_game_record` SET `seen_at` = IFNULL(`created_at`, NOW()) WHERE `seen_at` IS NULL',
  'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @idx := (
  SELECT COUNT(*) FROM information_schema.STATISTICS
  WHERE TABLE_SCHEMA = @db AND TABLE_NAME = 'feeding_game_record' AND INDEX_NAME = 'idx_target_seen'
);
SET @sql := IF(@idx = 0,
  'ALTER TABLE `feeding_game_record` ADD INDEX `idx_target_seen` (`target_user_id`, `seen_at`)',
  'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SELECT 'feeding_game_record.seen_at 已就绪（love_app）' AS status;
