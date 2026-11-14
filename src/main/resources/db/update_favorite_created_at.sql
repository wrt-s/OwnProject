-- 为菜品收藏表补充收藏时间字段 created_at（若不存在）。
-- 可重复执行：用 information_schema 判断列是否已存在。
-- 线上实际库名是 love_app（不是 love_order_system）。
-- 执行前可按环境切换当前库，例如：
--   USE love_app;
-- 若已选中目标库，下面的 DATABASE() 会自动使用当前库。
-- 旧数据若没有收藏时间，该列保持 NULL，列表会排在后面，界面不展示具体时间。

SET @db := DATABASE();

SET @exists := (
  SELECT COUNT(*) FROM information_schema.COLUMNS
  WHERE TABLE_SCHEMA = @db AND TABLE_NAME = 'dish_favorite' AND COLUMN_NAME = 'created_at'
);
SET @sql := IF(@exists = 0,
  'ALTER TABLE `dish_favorite` ADD COLUMN `created_at` DATETIME NULL DEFAULT NULL COMMENT ''收藏时间（Asia/Shanghai）'' AFTER `dish_id`',
  'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;
