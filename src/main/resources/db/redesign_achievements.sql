-- 成就模块重设计（布布大厨）
-- 目标：去油腻文案、区分点单方/做餐方、保留已解锁记录（按 achievement_id）

USE love_app;

-- 增加目标角色列（若不存在）
SET @col_exists = (
    SELECT COUNT(*) FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = 'love_app' AND TABLE_NAME = 'achievement' AND COLUMN_NAME = 'target_role'
);
SET @sql = IF(@col_exists = 0,
    'ALTER TABLE `achievement` ADD COLUMN `target_role` VARCHAR(20) NOT NULL DEFAULT ''ORDERER'' COMMENT ''ORDERER/CHEF/ALL'' AFTER `reward_coins`',
    'SELECT "target_role exists" AS message');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @col2 = (
    SELECT COUNT(*) FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = 'love_app' AND TABLE_NAME = 'achievement' AND COLUMN_NAME = 'category'
);
SET @sql2 = IF(@col2 = 0,
    'ALTER TABLE `achievement` ADD COLUMN `category` VARCHAR(40) DEFAULT ''日常点单'' COMMENT ''展示分类'' AFTER `target_role`',
    'SELECT "category exists" AS message');
PREPARE stmt2 FROM @sql2; EXECUTE stmt2; DEALLOCATE PREPARE stmt2;

-- 更新旧 5 条（保留 id，已解锁用户不丢）
UPDATE `achievement` SET
  `name`='第一顿', `description`='完成第一次点单', `icon`='🎉',
  `condition_type`='order_count', `condition_value`=1,
  `reward`='爱心币小奖励', `reward_coins`=10,
  `target_role`='ORDERER', `category`='点单日常', `is_active`=1
WHERE `id`=1;

UPDATE `achievement` SET
  `name`='越点越香', `description`='累计完成 10 次点单', `icon`='🍱',
  `condition_type`='order_count', `condition_value`=10,
  `reward`='爱心币奖励', `reward_coins`=30,
  `target_role`='ORDERER', `category`='点单日常', `is_active`=1
WHERE `id`=2;

UPDATE `achievement` SET
  `name`='一周食光', `description`='连续 7 天都有点单', `icon`='☀️',
  `condition_type`='consecutive_days', `condition_value`=7,
  `reward`='爱心币奖励', `reward_coins`=50,
  `target_role`='ORDERER', `category`='坚持小目标', `is_active`=1
WHERE `id`=3;

UPDATE `achievement` SET
  `name`='菜单收集家', `description`='菜单上的在售菜都点过一遍', `icon`='🧾',
  `condition_type`='try_all_dishes', `condition_value`=0,
  `reward`='爱心币奖励', `reward_coins`=40,
  `target_role`='ORDERER', `category`='探索菜单', `is_active`=1
WHERE `id`=4;

-- 原「宠妻狂魔」→「常驻餐桌」
UPDATE `achievement` SET
  `name`='常驻餐桌', `description`='累计完成 50 次点单', `icon`='🏡',
  `condition_type`='order_count', `condition_value`=50,
  `reward`='爱心币大奖励', `reward_coins`=100,
  `target_role`='ORDERER', `category`='点单日常', `is_active`=1
WHERE `id`=5;

-- 新增点单方成就（按 name 幂等）
INSERT INTO `achievement` (`name`,`description`,`icon`,`condition_type`,`condition_value`,`reward`,`reward_coins`,`target_role`,`category`,`is_active`)
SELECT '半月食记','累计完成 30 次点单','📔','order_count',30,'爱心币奖励',50,'ORDERER','点单日常',1
FROM DUAL WHERE NOT EXISTS (SELECT 1 FROM `achievement` WHERE `name`='半月食记');

INSERT INTO `achievement` (`name`,`description`,`icon`,`condition_type`,`condition_value`,`reward`,`reward_coins`,`target_role`,`category`,`is_active`)
SELECT '百次餐桌','累计完成 100 次点单','🏅','order_count',100,'爱心币大奖励',120,'ORDERER','点单日常',1
FROM DUAL WHERE NOT EXISTS (SELECT 1 FROM `achievement` WHERE `name`='百次餐桌');

-- 做餐方成就
INSERT INTO `achievement` (`name`,`description`,`icon`,`condition_type`,`condition_value`,`reward`,`reward_coins`,`target_role`,`category`,`is_active`)
SELECT '开张大吉','完成第 1 单出餐','🍳','cook_count',1,'爱心币小奖励',10,'CHEF','做餐日常',1
FROM DUAL WHERE NOT EXISTS (SELECT 1 FROM `achievement` WHERE `name`='开张大吉');

INSERT INTO `achievement` (`name`,`description`,`icon`,`condition_type`,`condition_value`,`reward`,`reward_coins`,`target_role`,`category`,`is_active`)
SELECT '炉火渐旺','累计完成出餐 20 次','🔥','cook_count',20,'爱心币奖励',40,'CHEF','做餐日常',1
FROM DUAL WHERE NOT EXISTS (SELECT 1 FROM `achievement` WHERE `name`='炉火渐旺');

INSERT INTO `achievement` (`name`,`description`,`icon`,`condition_type`,`condition_value`,`reward`,`reward_coins`,`target_role`,`category`,`is_active`)
SELECT '七日掌勺','连续 7 天都有完成出餐','🗓️','cook_consecutive_days',7,'爱心币奖励',50,'CHEF','坚持小目标',1
FROM DUAL WHERE NOT EXISTS (SELECT 1 FROM `achievement` WHERE `name`='七日掌勺');

INSERT INTO `achievement` (`name`,`description`,`icon`,`condition_type`,`condition_value`,`reward`,`reward_coins`,`target_role`,`category`,`is_active`)
SELECT '百次掌勺','累计完成出餐 100 次','👨‍🍳','cook_count',100,'爱心币大奖励',100,'CHEF','做餐日常',1
FROM DUAL WHERE NOT EXISTS (SELECT 1 FROM `achievement` WHERE `name`='百次掌勺');

SELECT id,name,description,icon,condition_type,condition_value,reward_coins,target_role,category,is_active
FROM `achievement` ORDER BY id;