-- 家人位置足迹：按时间追加的轨迹记录（可重复执行）。
-- 线上实际库名是 love_app（不是 love_order_system）。
-- 执行前可按环境切换当前库，例如：
--   USE love_app;
-- 若已选中目标库，CREATE TABLE IF NOT EXISTS 可安全重复执行。

CREATE TABLE IF NOT EXISTS `family_member_location_trail` (
    `id` BIGINT PRIMARY KEY AUTO_INCREMENT COMMENT '主键',
    `family_id` BIGINT NOT NULL DEFAULT 1 COMMENT '家庭/情侣共同空间ID',
    `user_id` BIGINT NOT NULL COMMENT '用户ID',
    `nickname` VARCHAR(64) NULL COMMENT '上报时昵称快照',
    `role` VARCHAR(16) NULL COMMENT '上报时角色 ORDERER/CHEF',
    `lat` DOUBLE NOT NULL COMMENT '纬度',
    `lng` DOUBLE NOT NULL COMMENT '经度',
    `accuracy` DOUBLE NULL COMMENT '精度（米）',
    `place_name` VARCHAR(128) NULL COMMENT '位置名称/POI',
    `street` VARCHAR(255) NULL COMMENT '街道/门牌',
    `address` VARCHAR(512) NULL COMMENT '完整地址',
    `recorded_at` DATETIME NOT NULL COMMENT '足迹时间（Asia/Shanghai）',
    `created_at` DATETIME DEFAULT CURRENT_TIMESTAMP COMMENT '首次写入时间',
    `updated_at` DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间（短时未移动时原地更新）',
    INDEX `idx_trail_family_user_time` (`family_id`, `user_id`, `recorded_at`),
    INDEX `idx_trail_family_time` (`family_id`, `recorded_at`),
    INDEX `idx_trail_recorded_at` (`recorded_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='家人位置足迹 - 按时间追加，默认保留最近30天';

-- 可重复清理：删除 30 天前的足迹（按 recorded_at）。
-- 应用内也会在每天 03:15（Asia/Shanghai）以及查询足迹时做同样的轻量清理。
DELETE FROM `family_member_location_trail`
WHERE `recorded_at` < DATE_SUB(NOW(), INTERVAL 30 DAY);
