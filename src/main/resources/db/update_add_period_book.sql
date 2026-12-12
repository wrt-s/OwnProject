-- 生理期小本（家庭一本，可重复执行）
USE love_order_system;

CREATE TABLE IF NOT EXISTS `period_settings` (
  `id` BIGINT NOT NULL AUTO_INCREMENT,
  `family_id` BIGINT NOT NULL COMMENT '家庭ID',
  `cycle_length` INT NOT NULL DEFAULT 28 COMMENT '平均周期天数（用于粗估）',
  `period_length` INT NOT NULL DEFAULT 5 COMMENT '默认经期天数提示',
  `remind_enabled` TINYINT NOT NULL DEFAULT 0 COMMENT '是否开启提前提醒',
  `remind_days_before` INT NOT NULL DEFAULT 3 COMMENT '预计开始前几天提醒',
  `notice_acked_at` DATETIME DEFAULT NULL COMMENT '知情同意时间',
  `notice_acked_by` BIGINT DEFAULT NULL,
  `last_remind_pred_date` DATE DEFAULT NULL COMMENT '已提醒过的预计开始日，防重复',
  `updated_by` BIGINT DEFAULT NULL,
  `created_at` DATETIME NOT NULL,
  `updated_at` DATETIME NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_family` (`family_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='生理期家庭设置';

CREATE TABLE IF NOT EXISTS `period_day` (
  `id` BIGINT NOT NULL AUTO_INCREMENT,
  `family_id` BIGINT NOT NULL,
  `day_date` DATE NOT NULL COMMENT '上海日历日',
  `in_period` TINYINT NOT NULL DEFAULT 1 COMMENT '1=经期日',
  `flow` VARCHAR(16) DEFAULT NULL COMMENT 'LIGHT/MID/HEAVY',
  `pain` INT DEFAULT NULL COMMENT '0-3',
  `symptoms` VARCHAR(255) DEFAULT NULL COMMENT '逗号症状标签',
  `note` VARCHAR(200) DEFAULT NULL,
  `recorded_by` BIGINT NOT NULL COMMENT '首次记录人',
  `updated_by` BIGINT NOT NULL COMMENT '最后修改人',
  `created_at` DATETIME NOT NULL,
  `updated_at` DATETIME NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_family_day` (`family_id`, `day_date`),
  KEY `idx_family_date` (`family_id`, `day_date`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='生理期按日记录（家庭一本）';

SELECT 'period_settings / period_day 已就绪' AS status;
