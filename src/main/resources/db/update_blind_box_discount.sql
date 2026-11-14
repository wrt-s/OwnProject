-- 盲盒抽中 8 折优惠字段（可重复执行）
-- original_price / discount_price / price_type / expires_at / used_order_id
USE love_order_system;

SET @db := DATABASE();

SET @exists := (
  SELECT COUNT(*) FROM information_schema.COLUMNS
  WHERE TABLE_SCHEMA = @db AND TABLE_NAME = 'blind_box_record' AND COLUMN_NAME = 'original_price'
);
SET @sql := IF(@exists = 0,
  'ALTER TABLE `blind_box_record` ADD COLUMN `original_price` INT DEFAULT NULL COMMENT ''抽中时原价'' AFTER `dish_price`',
  'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @exists := (
  SELECT COUNT(*) FROM information_schema.COLUMNS
  WHERE TABLE_SCHEMA = @db AND TABLE_NAME = 'blind_box_record' AND COLUMN_NAME = 'discount_price'
);
SET @sql := IF(@exists = 0,
  'ALTER TABLE `blind_box_record` ADD COLUMN `discount_price` INT DEFAULT NULL COMMENT ''8折后价格'' AFTER `original_price`',
  'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @exists := (
  SELECT COUNT(*) FROM information_schema.COLUMNS
  WHERE TABLE_SCHEMA = @db AND TABLE_NAME = 'blind_box_record' AND COLUMN_NAME = 'price_type'
);
SET @sql := IF(@exists = 0,
  'ALTER TABLE `blind_box_record` ADD COLUMN `price_type` VARCHAR(20) DEFAULT NULL COMMENT ''价格类型：爱心币/亲亲/抱抱'' AFTER `discount_price`',
  'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @exists := (
  SELECT COUNT(*) FROM information_schema.COLUMNS
  WHERE TABLE_SCHEMA = @db AND TABLE_NAME = 'blind_box_record' AND COLUMN_NAME = 'expires_at'
);
SET @sql := IF(@exists = 0,
  'ALTER TABLE `blind_box_record` ADD COLUMN `expires_at` DATETIME DEFAULT NULL COMMENT ''优惠截止时间（抽取后24小时）'' AFTER `price_type`',
  'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @exists := (
  SELECT COUNT(*) FROM information_schema.COLUMNS
  WHERE TABLE_SCHEMA = @db AND TABLE_NAME = 'blind_box_record' AND COLUMN_NAME = 'used_order_id'
);
SET @sql := IF(@exists = 0,
  'ALTER TABLE `blind_box_record` ADD COLUMN `used_order_id` BIGINT DEFAULT NULL COMMENT ''核销订单ID，非空表示已使用'' AFTER `expires_at`',
  'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @exists := (
  SELECT COUNT(*) FROM information_schema.STATISTICS
  WHERE TABLE_SCHEMA = @db AND TABLE_NAME = 'blind_box_record' AND INDEX_NAME = 'idx_used_order'
);
SET @sql := IF(@exists = 0,
  'ALTER TABLE `blind_box_record` ADD INDEX `idx_used_order` (`used_order_id`)',
  'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @exists := (
  SELECT COUNT(*) FROM information_schema.STATISTICS
  WHERE TABLE_SCHEMA = @db AND TABLE_NAME = 'blind_box_record' AND INDEX_NAME = 'idx_expires'
);
SET @sql := IF(@exists = 0,
  'ALTER TABLE `blind_box_record` ADD INDEX `idx_expires` (`expires_at`)',
  'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SELECT 'blind_box_record 优惠字段已就绪' AS status;
