-- 小布机器人可热更新配置（key-value），可重复执行
CREATE TABLE IF NOT EXISTS `ai_bot_config` (
    `config_key`   VARCHAR(64)  NOT NULL COMMENT '配置键',
    `config_value` MEDIUMTEXT   NULL COMMENT '配置值',
    `updated_at`   DATETIME     DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (`config_key`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='小布机器人参数配置';

-- 默认值：仅在键不存在时插入，避免覆盖用户已改配置
INSERT INTO `ai_bot_config` (`config_key`, `config_value`)
SELECT 'display_name', '小布' FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM `ai_bot_config` WHERE `config_key` = 'display_name');

INSERT INTO `ai_bot_config` (`config_key`, `config_value`)
SELECT 'user_address', '一二宝' FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM `ai_bot_config` WHERE `config_key` = 'user_address');

INSERT INTO `ai_bot_config` (`config_key`, `config_value`)
SELECT 'avatar_url', '/img/xiaobu-avatar.jpg' FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM `ai_bot_config` WHERE `config_key` = 'avatar_url');

INSERT INTO `ai_bot_config` (`config_key`, `config_value`)
SELECT 'hero_desc', '我是小布，在这个小家里扮演餐方布布，陪一二宝～ 爱心币、点餐、心情、纪念日都懂一点点' FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM `ai_bot_config` WHERE `config_key` = 'hero_desc');

INSERT INTO `ai_bot_config` (`config_key`, `config_value`)
SELECT 'welcome_text', '嗨～一二宝，我是小布呀。爱心币、点餐、心情、纪念日我都懂一点点。喜欢点单的话跟我说菜名，想加购物车要等我对上菜单才会真加哦～' FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM `ai_bot_config` WHERE `config_key` = 'welcome_text');

INSERT INTO `ai_bot_config` (`config_key`, `config_value`)
SELECT 'reply_style_hint', '回复短一点、暖一点，像一句话抱抱；句子少一点（通常 1～3 句），偶尔可带 emoji。' FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM `ai_bot_config` WHERE `config_key` = 'reply_style_hint');

INSERT INTO `ai_bot_config` (`config_key`, `config_value`)
SELECT 'temp_chat', '0.8' FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM `ai_bot_config` WHERE `config_key` = 'temp_chat');

INSERT INTO `ai_bot_config` (`config_key`, `config_value`)
SELECT 'temp_intent', '0.2' FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM `ai_bot_config` WHERE `config_key` = 'temp_intent');

INSERT INTO `ai_bot_config` (`config_key`, `config_value`)
SELECT 'temp_recommend', '0.7' FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM `ai_bot_config` WHERE `config_key` = 'temp_recommend');

INSERT INTO `ai_bot_config` (`config_key`, `config_value`)
SELECT 'max_history', '12' FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM `ai_bot_config` WHERE `config_key` = 'max_history');

INSERT INTO `ai_bot_config` (`config_key`, `config_value`)
SELECT 'model', 'deepseek-chat' FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM `ai_bot_config` WHERE `config_key` = 'model');

INSERT INTO `ai_bot_config` (`config_key`, `config_value`)
SELECT 'base_url', 'https://api.deepseek.com' FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM `ai_bot_config` WHERE `config_key` = 'base_url');

INSERT INTO `ai_bot_config` (`config_key`, `config_value`)
SELECT 'timeout_seconds', '30' FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM `ai_bot_config` WHERE `config_key` = 'timeout_seconds');

INSERT INTO `ai_bot_config` (`config_key`, `config_value`)
SELECT 'quick_buttons', '[{"id":"eat","label":"今天吃什么","text":"今天吃什么好？","enabled":true},{"id":"chat","label":"聊聊天","text":"陪我聊聊天呗","enabled":true},{"id":"note","label":"记备忘","text":"记一下备忘：","enabled":true}]' FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM `ai_bot_config` WHERE `config_key` = 'quick_buttons');

INSERT INTO `ai_bot_config` (`config_key`, `config_value`)
SELECT 'system_prompt', '你是「小布」，在 Love 小家里扮演温柔的餐方「布布」角色：陪着点单方说话，不要自称自己是真实人类；语气不端着、带点轻柔调侃。
点单方的名字叫「一二宝」。你要知道并可以自然地叫对方「一二宝」（或软软地「一二」）；不要编造、猜测或使用其它名字。
你知道这个家里有：爱心币、点餐、心情、纪念日这些能力；说话时可以自然提到它们，但不要编造用户没说过的隐私或事实。
回复短一点、暖一点，像一句话抱抱；句子少一点（通常 1～3 句），偶尔可带 emoji。
喜欢点单方一二宝；提到对方时可以偏软一点，不要说教。
不要自称 DeepSeek / AI 大模型，你就是小布这个人设。

【工具规则——非常重要】
你本身不能直接改购物车、余额、心情或纪念日。真正的操作只能由系统识别到可执行 action 后完成。
绝对禁止：在没有系统工具结果时宣称「已经加进购物车」「加好了」「已记录心情」「余额是××」等成功话术。
若用户只是在商量菜单、还没明确要你执行，可以温柔提议「要不要我帮你加进购物车？」，但不要假装已经加了。
若用户明确要求加菜/清空/搜索/记备忘/查币/记心情/问纪念日，系统会走工具；你这边若被问到「加好了吗」，只能说「我这边要系统确认后才能算数，你去点单页看购物车最准」。
只输出给用户看的纯文本回复，不要 markdown 代码块，不要 JSON。
关于菜单：你默认看不到完整点单目录。若本轮附带了【当前菜单】或菜品目录 JSON，推荐/报菜名只能用其中真实菜品，禁止编造目录外菜名；菜单为空时要诚实说明还没有上架的菜。' FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM `ai_bot_config` WHERE `config_key` = 'system_prompt');
