-- Todo reminder: relative to dueDate (days ahead + clock), align anniversary model
-- Safe to re-run: information_schema checks. Migrates old DATETIME reminder_time -> TIME.

SET @db := DATABASE();

-- reminder_days
SET @exists := (
  SELECT COUNT(*) FROM information_schema.COLUMNS
  WHERE TABLE_SCHEMA = @db AND TABLE_NAME = 'todo_item' AND COLUMN_NAME = 'reminder_days'
);
SET @sql := IF(@exists = 0,
  'ALTER TABLE `todo_item` ADD COLUMN `reminder_days` INT NOT NULL DEFAULT 1 COMMENT ''提前几天提醒（0=截止当天）'' AFTER `due_date`',
  'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- reminder_enabled (may already exist from old script)
SET @exists := (
  SELECT COUNT(*) FROM information_schema.COLUMNS
  WHERE TABLE_SCHEMA = @db AND TABLE_NAME = 'todo_item' AND COLUMN_NAME = 'reminder_enabled'
);
SET @sql := IF(@exists = 0,
  'ALTER TABLE `todo_item` ADD COLUMN `reminder_enabled` TINYINT NOT NULL DEFAULT 0 COMMENT ''是否开启提前提醒'' AFTER `reminder_days`',
  'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- last_reminder_sent_at
SET @exists := (
  SELECT COUNT(*) FROM information_schema.COLUMNS
  WHERE TABLE_SCHEMA = @db AND TABLE_NAME = 'todo_item' AND COLUMN_NAME = 'last_reminder_sent_at'
);
SET @sql := IF(@exists = 0,
  'ALTER TABLE `todo_item` ADD COLUMN `last_reminder_sent_at` DATETIME NULL DEFAULT NULL COMMENT ''上次提醒发送时间（同日去重）'' AFTER `reminder_enabled`',
  'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- Determine current reminder_time type
SET @dtype := (
  SELECT DATA_TYPE FROM information_schema.COLUMNS
  WHERE TABLE_SCHEMA = @db AND TABLE_NAME = 'todo_item' AND COLUMN_NAME = 'reminder_time'
  LIMIT 1
);

-- Case A: column missing -> add TIME
SET @sql := IF(@dtype IS NULL,
  'ALTER TABLE `todo_item` ADD COLUMN `reminder_time` TIME NOT NULL DEFAULT ''09:00:00'' COMMENT ''提醒时刻（几点）'' AFTER `last_reminder_sent_at`',
  'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- Refresh dtype
SET @dtype := (
  SELECT DATA_TYPE FROM information_schema.COLUMNS
  WHERE TABLE_SCHEMA = @db AND TABLE_NAME = 'todo_item' AND COLUMN_NAME = 'reminder_time'
  LIMIT 1
);
SET @need_migrate := IF(@dtype IN ('datetime', 'timestamp'), 1, 0);

-- Case B: datetime/timestamp -> stage clock, drop old, rename
SET @exists_clock := (
  SELECT COUNT(*) FROM information_schema.COLUMNS
  WHERE TABLE_SCHEMA = @db AND TABLE_NAME = 'todo_item' AND COLUMN_NAME = 'reminder_time_clock'
);
SET @sql := IF(@need_migrate = 1 AND @exists_clock = 0,
  'ALTER TABLE `todo_item` ADD COLUMN `reminder_time_clock` TIME NULL DEFAULT NULL COMMENT ''临时：从旧 DATETIME 迁出的时刻'' AFTER `reminder_time`',
  'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @sql := IF(@need_migrate = 1,
  'UPDATE `todo_item` SET `reminder_time_clock` = IFNULL(TIME(`reminder_time`), ''09:00:00'') WHERE `reminder_time_clock` IS NULL',
  'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @idx := (
  SELECT COUNT(*) FROM information_schema.STATISTICS
  WHERE TABLE_SCHEMA = @db AND TABLE_NAME = 'todo_item' AND INDEX_NAME = 'idx_reminder_time'
);
SET @sql := IF(@need_migrate = 1 AND @idx > 0,
  'ALTER TABLE `todo_item` DROP INDEX `idx_reminder_time`',
  'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @sql := IF(@need_migrate = 1,
  'ALTER TABLE `todo_item` DROP COLUMN `reminder_time`',
  'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- If staging clock exists and final TIME column missing, promote staging
SET @exists_clock := (
  SELECT COUNT(*) FROM information_schema.COLUMNS
  WHERE TABLE_SCHEMA = @db AND TABLE_NAME = 'todo_item' AND COLUMN_NAME = 'reminder_time_clock'
);
SET @dtype := (
  SELECT DATA_TYPE FROM information_schema.COLUMNS
  WHERE TABLE_SCHEMA = @db AND TABLE_NAME = 'todo_item' AND COLUMN_NAME = 'reminder_time'
  LIMIT 1
);
SET @sql := IF(@exists_clock > 0 AND @dtype IS NULL,
  'UPDATE `todo_item` SET `reminder_time_clock` = ''09:00:00'' WHERE `reminder_time_clock` IS NULL',
  'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @sql := IF(@exists_clock > 0 AND @dtype IS NULL,
  'ALTER TABLE `todo_item` CHANGE COLUMN `reminder_time_clock` `reminder_time` TIME NOT NULL DEFAULT ''09:00:00'' COMMENT ''提醒时刻（几点）''',
  'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- If both TIME reminder_time and leftover clock exist, drop leftover
SET @exists_clock := (
  SELECT COUNT(*) FROM information_schema.COLUMNS
  WHERE TABLE_SCHEMA = @db AND TABLE_NAME = 'todo_item' AND COLUMN_NAME = 'reminder_time_clock'
);
SET @dtype := (
  SELECT DATA_TYPE FROM information_schema.COLUMNS
  WHERE TABLE_SCHEMA = @db AND TABLE_NAME = 'todo_item' AND COLUMN_NAME = 'reminder_time'
  LIMIT 1
);
SET @sql := IF(@exists_clock > 0 AND @dtype = 'time',
  'ALTER TABLE `todo_item` DROP COLUMN `reminder_time_clock`',
  'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- Ensure reminder_status still exists for兼容旧数据（不再作为调度依据）
SET @exists := (
  SELECT COUNT(*) FROM information_schema.COLUMNS
  WHERE TABLE_SCHEMA = @db AND TABLE_NAME = 'todo_item' AND COLUMN_NAME = 'reminder_status'
);
SET @sql := IF(@exists = 0,
  'ALTER TABLE `todo_item` ADD COLUMN `reminder_status` VARCHAR(20) NULL DEFAULT ''pending'' COMMENT ''旧提醒状态（兼容保留）'' AFTER `reminder_time`',
  'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

UPDATE `todo_item` SET `reminder_enabled` = 0 WHERE `reminder_enabled` IS NULL;
UPDATE `todo_item` SET `reminder_days` = 1 WHERE `reminder_days` IS NULL;
UPDATE `todo_item` SET `reminder_time` = '09:00:00' WHERE `reminder_time` IS NULL;
