-- Anniversary reminder clock + enable + dedupe (Asia/Shanghai scheduled job)
-- Safe to re-run: checks information_schema before ADD COLUMN

SET @db := DATABASE();

SET @exists := (
  SELECT COUNT(*) FROM information_schema.COLUMNS
  WHERE TABLE_SCHEMA = @db AND TABLE_NAME = 'anniversary' AND COLUMN_NAME = 'reminder_enabled'
);
SET @sql := IF(@exists = 0,
  'ALTER TABLE `anniversary` ADD COLUMN `reminder_enabled` TINYINT NOT NULL DEFAULT 1 COMMENT ''是否开启提前提醒'' AFTER `reminder_days`',
  'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @exists := (
  SELECT COUNT(*) FROM information_schema.COLUMNS
  WHERE TABLE_SCHEMA = @db AND TABLE_NAME = 'anniversary' AND COLUMN_NAME = 'reminder_time'
);
SET @sql := IF(@exists = 0,
  'ALTER TABLE `anniversary` ADD COLUMN `reminder_time` TIME NOT NULL DEFAULT ''09:00:00'' COMMENT ''提醒时刻（每天几点）'' AFTER `reminder_enabled`',
  'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @exists := (
  SELECT COUNT(*) FROM information_schema.COLUMNS
  WHERE TABLE_SCHEMA = @db AND TABLE_NAME = 'anniversary' AND COLUMN_NAME = 'last_reminder_sent_at'
);
SET @sql := IF(@exists = 0,
  'ALTER TABLE `anniversary` ADD COLUMN `last_reminder_sent_at` DATETIME NULL DEFAULT NULL COMMENT ''上次提醒发送时间（去重）'' AFTER `reminder_time`',
  'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

UPDATE `anniversary` SET `reminder_enabled` = 1 WHERE `reminder_enabled` IS NULL;
UPDATE `anniversary` SET `reminder_time` = '09:00:00' WHERE `reminder_time` IS NULL;
UPDATE `anniversary` SET `reminder_days` = 3 WHERE `reminder_days` IS NULL;
