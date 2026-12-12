-- 家庭管理：新增 family 表，支持注册 / 邀请码加入 / 家庭成员管理
-- 目标库：love_order_system
-- 设计说明：沿用 user.family_id 作为成员归属的唯一真相源，
--           family 表只存家庭元信息（名称 / 邀请码 / 创建人）。
--           这样现有所有基于 user.family_id 的业务查询无需改动。

CREATE TABLE IF NOT EXISTS `family` (
    `id` BIGINT PRIMARY KEY AUTO_INCREMENT COMMENT '家庭ID',
    `name` VARCHAR(50) NOT NULL DEFAULT '我们的小家' COMMENT '家庭名称',
    `invite_code` VARCHAR(16) NOT NULL COMMENT '邀请码（唯一，用于加入家庭）',
    `owner_id` BIGINT COMMENT '创建者用户ID',
    `created_at` DATETIME DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    UNIQUE KEY `uk_family_invite_code` (`invite_code`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='家庭表';

-- 默认家庭（兼容现有预置的 ORDERER/CHEF 两个账号 family_id=1）
INSERT INTO `family` (`id`, `name`, `invite_code`, `owner_id`)
SELECT 1, '佳宝和做餐方的小家', 'LOVE0001', 1
WHERE NOT EXISTS (SELECT 1 FROM `family` WHERE `id` = 1);

-- 家庭成员上限校验用：加入家庭时要按 family_id 数人数（SELECT ... FOR UPDATE），
-- 没有索引会导致全表加锁，影响并发注册。MySQL 8 不支持 CREATE INDEX IF NOT EXISTS，用预处理语句做成幂等。
SET @idx_exists := (
    SELECT COUNT(*) FROM information_schema.statistics
    WHERE table_schema = DATABASE() AND table_name = 'user' AND index_name = 'idx_family_id'
);
SET @ddl := IF(@idx_exists = 0,
    'ALTER TABLE `user` ADD INDEX `idx_family_id` (`family_id`)',
    'DO 0');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 校验
SELECT id, name, invite_code, owner_id FROM `family`;
