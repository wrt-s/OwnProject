-- 许愿菜（可重复执行）
USE love_order_system;

CREATE TABLE IF NOT EXISTS `wish_dish` (
    `id` BIGINT PRIMARY KEY AUTO_INCREMENT COMMENT '许愿ID',
    `family_id` BIGINT NOT NULL COMMENT '家庭ID',
    `user_id` BIGINT NOT NULL COMMENT '许愿人',
    `dish_id` BIGINT DEFAULT NULL COMMENT '菜单菜品ID，自定义许愿为空',
    `dish_name` VARCHAR(64) NOT NULL COMMENT '菜名（菜单名或自定义）',
    `remark` VARCHAR(200) DEFAULT NULL COMMENT '许愿备注',
    `status` VARCHAR(20) NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING/ACCEPTED/COMPLETED/CANCELLED/REJECTED',
    `accepted_by` BIGINT DEFAULT NULL COMMENT '接单/拒绝的厨师',
    `accepted_at` DATETIME DEFAULT NULL COMMENT '接单时间',
    `order_id` BIGINT DEFAULT NULL COMMENT '自动生成的订单ID',
    `close_reason` VARCHAR(200) DEFAULT NULL COMMENT '拒绝原因',
    `created_at` DATETIME DEFAULT CURRENT_TIMESTAMP COMMENT '许愿时间',
    `updated_at` DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    INDEX `idx_family_status` (`family_id`, `status`),
    INDEX `idx_user` (`user_id`),
    INDEX `idx_created` (`created_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='许愿菜';

SELECT 'wish_dish 表已就绪' AS status;
