-- 喂食大作战：记录被喂的对方（可重复执行）
USE love_order_system;

SET @db := DATABASE();

SET @exists := (
  SELECT COUNT(*) FROM information_schema.COLUMNS
  WHERE TABLE_SCHEMA = @db AND TABLE_NAME = 'feeding_game_record' AND COLUMN_NAME = 'target_user_id'
);
SET @sql := IF(@exists = 0,
  'ALTER TABLE `feeding_game_record` ADD COLUMN `target_user_id` BIGINT DEFAULT NULL COMMENT ''被喂的对方用户ID'' AFTER `user_id`',
  'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @exists := (
  SELECT COUNT(*) FROM information_schema.STATISTICS
  WHERE TABLE_SCHEMA = @db AND TABLE_NAME = 'feeding_game_record' AND INDEX_NAME = 'idx_target_user'
);
SET @sql := IF(@exists = 0,
  'ALTER TABLE `feeding_game_record` ADD INDEX `idx_target_user` (`target_user_id`)',
  'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SELECT 'feeding_game_record.target_user_id 已就绪' AS status;
