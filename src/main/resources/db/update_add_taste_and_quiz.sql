-- 今日口味 + 给对方出题（可重复执行）
-- 本地 IDEA 常用库 love_order_system；Docker/compose 常用 love_app，执行前请 USE 对应库。
-- 本脚本不要在未确认的环境下对线上直接执行。
USE love_order_system;

CREATE TABLE IF NOT EXISTS `taste_pick` (
  `id` BIGINT NOT NULL AUTO_INCREMENT COMMENT '记录ID',
  `family_id` BIGINT NOT NULL COMMENT '家庭ID',
  `taste_date` DATE NOT NULL COMMENT '当日日期（Asia/Shanghai）',
  `user_id` BIGINT NOT NULL COMMENT '选择人用户ID',
  `taste` VARCHAR(16) NOT NULL COMMENT '偏甜 / 偏咸 / 清淡',
  `submitted_at` DATETIME NOT NULL COMMENT '提交时间（Asia/Shanghai）',
  `invite_seen_at` DATETIME DEFAULT NULL COMMENT '对方已看过邀请的时间，空表示尚未弹出',
  `created_at` DATETIME NOT NULL COMMENT '创建时间（Asia/Shanghai）',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_family_date_user` (`family_id`, `taste_date`, `user_id`),
  KEY `idx_family_date` (`family_id`, `taste_date`),
  KEY `idx_invite` (`taste_date`, `invite_seen_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='今日口味选择';

CREATE TABLE IF NOT EXISTS `quiz_question` (
  `id` BIGINT NOT NULL AUTO_INCREMENT COMMENT '题目ID',
  `family_id` BIGINT NOT NULL COMMENT '家庭ID',
  `asker_user_id` BIGINT NOT NULL COMMENT '出题人用户ID',
  `answerer_user_id` BIGINT NOT NULL COMMENT '答题人用户ID',
  `title` VARCHAR(64) NOT NULL COMMENT '题目标题，如今晚想吃什么',
  `option_a` VARCHAR(64) NOT NULL COMMENT '选项A',
  `option_b` VARCHAR(64) NOT NULL COMMENT '选项B',
  `option_c` VARCHAR(64) DEFAULT NULL COMMENT '选项C，可空',
  `option_d` VARCHAR(64) DEFAULT NULL COMMENT '选项D，可空',
  `correct_option` CHAR(1) NOT NULL COMMENT '正确答案 A/B/C/D',
  `answer_option` CHAR(1) DEFAULT NULL COMMENT '对方作答 A/B/C/D',
  `answered_at` DATETIME DEFAULT NULL COMMENT '作答时间（Asia/Shanghai）',
  `is_correct` TINYINT DEFAULT NULL COMMENT '是否答中：1是 0否，未答为NULL',
  `reward_coins` INT NOT NULL DEFAULT 0 COMMENT '答中发放的爱心币数量',
  `rewarded` TINYINT NOT NULL DEFAULT 0 COMMENT '是否已发放爱心币',
  `invite_seen_at` DATETIME DEFAULT NULL COMMENT '答题方已看过邀请的时间',
  `created_at` DATETIME NOT NULL COMMENT '出题时间（Asia/Shanghai）',
  PRIMARY KEY (`id`),
  KEY `idx_family_created` (`family_id`, `created_at`),
  KEY `idx_answerer_pending` (`answerer_user_id`, `answered_at`, `invite_seen_at`),
  KEY `idx_asker` (`asker_user_id`, `created_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='给对方出题';

SELECT 'taste_pick / quiz_question 已就绪（love_app）' AS status;
