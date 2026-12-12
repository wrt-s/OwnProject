-- 今日运势（个人日签，可重复执行）
-- 本地常用库 love_order_system；执行前请 USE 对应库。
USE love_order_system;

CREATE TABLE IF NOT EXISTS `fortune_daily` (
  `id` BIGINT NOT NULL AUTO_INCREMENT COMMENT '记录ID',
  `user_id` BIGINT NOT NULL COMMENT '用户ID',
  `family_id` BIGINT DEFAULT NULL COMMENT '家庭ID（冗余）',
  `fortune_date` DATE NOT NULL COMMENT '运势日期（Asia/Shanghai）',
  `level` VARCHAR(16) NOT NULL COMMENT 'DAJI / XIAOJI / PING / XIAOXIN',
  `title` VARCHAR(64) NOT NULL COMMENT '等级标题，如今日大吉',
  `copy_text` VARCHAR(500) NOT NULL COMMENT '运势文案',
  `dish_id` BIGINT DEFAULT NULL COMMENT '推荐菜ID',
  `dish_name` VARCHAR(128) DEFAULT NULL COMMENT '推荐菜名冗余',
  `seed` VARCHAR(64) DEFAULT NULL COMMENT '生成种子',
  `created_at` DATETIME NOT NULL COMMENT '揭晓时间（Asia/Shanghai）',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_user_date` (`user_id`, `fortune_date`),
  KEY `idx_family_date` (`family_id`, `fortune_date`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='今日运势个人日签';

SELECT 'fortune_daily 已就绪' AS status;
