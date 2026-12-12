-- 布布解梦 + 记梦 7 天成就（可重复执行）
USE love_order_system;

CREATE TABLE IF NOT EXISTS `dream_interpret` (
  `id` BIGINT NOT NULL AUTO_INCREMENT COMMENT '记录ID',
  `user_id` BIGINT NOT NULL COMMENT '记梦人',
  `family_id` BIGINT DEFAULT NULL COMMENT '家庭ID',
  `dream_date` DATE NOT NULL COMMENT '上海日历日（计次）',
  `dream_text` VARCHAR(1000) NOT NULL COMMENT '梦境原文',
  `tags` VARCHAR(128) DEFAULT NULL COMMENT '逗号标签',
  `mood` VARCHAR(32) DEFAULT NULL COMMENT 'SWEET/BUSTLE/FOOD/CALM/MISS/OTHER',
  `mood_label` VARCHAR(32) DEFAULT NULL COMMENT '展示标签',
  `interpret_text` VARCHAR(1500) NOT NULL COMMENT '解说文案',
  `tip_text` VARCHAR(255) DEFAULT NULL COMMENT '今晚小叮嘱',
  `dish_id` BIGINT DEFAULT NULL COMMENT '弱推荐菜',
  `dish_name` VARCHAR(128) DEFAULT NULL,
  `engine` VARCHAR(16) NOT NULL DEFAULT 'RULE' COMMENT 'RULE / AI',
  `fortune_egg` TINYINT NOT NULL DEFAULT 0 COMMENT '是否附运势同日彩蛋',
  `shared_at` DATETIME DEFAULT NULL COMMENT '发给对方的时间',
  `shared_to_user_id` BIGINT DEFAULT NULL COMMENT '对方用户ID',
  `partner_seen_at` DATETIME DEFAULT NULL COMMENT '对方已看邀请',
  `created_at` DATETIME NOT NULL COMMENT '创建时间',
  PRIMARY KEY (`id`),
  KEY `idx_user_date` (`user_id`, `dream_date`),
  KEY `idx_user_created` (`user_id`, `created_at`),
  KEY `idx_share_pending` (`shared_to_user_id`, `partner_seen_at`, `shared_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='布布解梦记录';

INSERT INTO `achievement` (`name`,`description`,`icon`,`condition_type`,`condition_value`,`reward`,`reward_coins`,`target_role`,`category`,`is_active`)
SELECT '记梦七夜','连续 7 天都有记梦解梦','🌙','dream_consecutive_days',7,'月亮徽章',0,'ALL','玩法趣味',1
FROM DUAL WHERE NOT EXISTS (SELECT 1 FROM `achievement` WHERE `name`='记梦七夜');

SELECT 'dream_interpret / 记梦七夜 已就绪' AS status;
