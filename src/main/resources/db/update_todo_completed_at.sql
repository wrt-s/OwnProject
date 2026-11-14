-- 为家庭待办表补充完成时间字段 completed_at（若不存在）。
-- 可重复执行：用 information_schema 判断列是否已存在。
-- 线上实际库名是 love_app（不是 love_order_system）。
-- 执行前可按环境切换当前库，例如：
--   USE love_app;
-- 若已选中目标库，下面的 DATABASE() 会自动使用当前库。

SET @db := DATABASE();

SET @exists := (
  SELECT COUNT(*) FROM information_schema.COLUMNS
  WHERE TABLE_SCHEMA = @db AND TABLE_NAME = 'todo_item' AND COLUMN_NAME = 'completed_at'
);
SET @sql := IF(@exists = 0,
  'ALTER TABLE `todo_item` ADD COLUMN `completed_at` DATETIME NULL DEFAULT NULL COMMENT ''完成时间（Asia/Shanghai）'' AFTER `due_date`',
  'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;
