package com.wrt.excel.order.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wrt.excel.order.entity.AiBotConfig;
import com.wrt.excel.order.mapper.AiBotConfigMapper;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 小布参数：启动加载 + 保存刷新内存缓存，聊天链路读缓存即可热更新。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AiBotConfigService {

    public static final String KEY_DISPLAY_NAME = "display_name";
    public static final String KEY_SYSTEM_PROMPT = "system_prompt";
    public static final String KEY_USER_ADDRESS = "user_address";
    public static final String KEY_WELCOME_TEXT = "welcome_text";
    public static final String KEY_HERO_DESC = "hero_desc";
    public static final String KEY_QUICK_BUTTONS = "quick_buttons";
    public static final String KEY_TEMP_CHAT = "temp_chat";
    public static final String KEY_TEMP_INTENT = "temp_intent";
    public static final String KEY_TEMP_RECOMMEND = "temp_recommend";
    public static final String KEY_MODEL = "model";
    public static final String KEY_BASE_URL = "base_url";
    public static final String KEY_TIMEOUT = "timeout_seconds";
    public static final String KEY_API_KEY = "api_key";
    public static final String KEY_AVATAR_URL = "avatar_url";
    public static final String KEY_MAX_HISTORY = "max_history";
    public static final String KEY_REPLY_STYLE = "reply_style_hint";

    public static final String DEFAULT_DISPLAY_NAME = "小布";
    public static final String DEFAULT_USER_ADDRESS = "一二宝";
    public static final String DEFAULT_AVATAR = "/img/xiaobu-avatar.jpg";
    public static final String DEFAULT_HERO_DESC =
            "我是小布，在这个小家里扮演餐方布布，陪一二宝～ 爱心币、点餐、心情、纪念日都懂一点点";
    public static final String DEFAULT_WELCOME =
            "嗨～一二宝，我是小布呀。爱心币、点餐、心情、纪念日我都懂一点点。喜欢点单的话跟我说菜名，想加购物车要等我对上菜单才会真加哦～";
    public static final String DEFAULT_REPLY_STYLE =
            "回复短一点、暖一点，像一句话抱抱；句子少一点（通常 1～3 句），偶尔可带 emoji。";
    public static final String DEFAULT_QUICK_BUTTONS_JSON =
            "[{\"id\":\"eat\",\"label\":\"今天吃什么\",\"text\":\"今天吃什么好？\",\"enabled\":true},"
                    + "{\"id\":\"chat\",\"label\":\"聊聊天\",\"text\":\"陪我聊聊天呗\",\"enabled\":true},"
                    + "{\"id\":\"note\",\"label\":\"记备忘\",\"text\":\"记一下备忘：\",\"enabled\":true}]";

    /** 与 DeepSeekService 原 XIAOBU_SYSTEM 对齐 */
    public static final String DEFAULT_SYSTEM_PROMPT = """
            你是「小布」，在 Love 小家里扮演温柔的餐方「布布」角色：陪着点单方说话，不要自称自己是真实人类；语气不端着、带点轻柔调侃。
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
            关于菜单：你默认看不到完整点单目录。若本轮附带了【当前菜单】或菜品目录 JSON，推荐/报菜名只能用其中真实菜品，禁止编造目录外菜名；菜单为空时要诚实说明还没有上架的菜。
            """;

    private final AiBotConfigMapper aiBotConfigMapper;
    private final ObjectMapper objectMapper;

    @Value("${deepseek.api-key:}")
    private String ymlApiKey;

    @Value("${deepseek.base-url:https://api.deepseek.com}")
    private String ymlBaseUrl;

    @Value("${deepseek.model:deepseek-chat}")
    private String ymlModel;

    @Value("${deepseek.timeout-seconds:30}")
    private int ymlTimeoutSeconds;

    private final ConcurrentHashMap<String, String> cache = new ConcurrentHashMap<>();

    @PostConstruct
    public void init() {
        reloadFromDb();
        ensureDefaultsPersisted();
        log.info("小布配置已加载，keys={}", cache.keySet());
    }

    public synchronized void reloadFromDb() {
        cache.clear();
        List<AiBotConfig> rows = aiBotConfigMapper.selectList(new QueryWrapper<>());
        if (rows != null) {
            for (AiBotConfig row : rows) {
                if (row != null && StringUtils.hasText(row.getConfigKey())) {
                    cache.put(row.getConfigKey(), row.getConfigValue() == null ? "" : row.getConfigValue());
                }
            }
        }
    }

    /** 缺键时写入默认，保证管理页能看到完整表单 */
    private void ensureDefaultsPersisted() {
        Map<String, String> defaults = defaultMap();
        for (Map.Entry<String, String> e : defaults.entrySet()) {
            if (!cache.containsKey(e.getKey()) || !StringUtils.hasText(cache.get(e.getKey()))) {
                // api_key 允许空：未配置时用 yml
                if (KEY_API_KEY.equals(e.getKey()) && !StringUtils.hasText(e.getValue())) {
                    continue;
                }
                if (!cache.containsKey(e.getKey())) {
                    putAndPersist(e.getKey(), e.getValue());
                }
            }
        }
    }

    private Map<String, String> defaultMap() {
        Map<String, String> m = new LinkedHashMap<>();
        m.put(KEY_DISPLAY_NAME, DEFAULT_DISPLAY_NAME);
        m.put(KEY_SYSTEM_PROMPT, DEFAULT_SYSTEM_PROMPT);
        m.put(KEY_USER_ADDRESS, DEFAULT_USER_ADDRESS);
        m.put(KEY_WELCOME_TEXT, DEFAULT_WELCOME);
        m.put(KEY_HERO_DESC, DEFAULT_HERO_DESC);
        m.put(KEY_QUICK_BUTTONS, DEFAULT_QUICK_BUTTONS_JSON);
        m.put(KEY_TEMP_CHAT, "0.8");
        m.put(KEY_TEMP_INTENT, "0.2");
        m.put(KEY_TEMP_RECOMMEND, "0.7");
        m.put(KEY_MODEL, StringUtils.hasText(ymlModel) ? ymlModel : "deepseek-chat");
        m.put(KEY_BASE_URL, StringUtils.hasText(ymlBaseUrl) ? ymlBaseUrl : "https://api.deepseek.com");
        m.put(KEY_TIMEOUT, String.valueOf(ymlTimeoutSeconds > 0 ? ymlTimeoutSeconds : 30));
        m.put(KEY_AVATAR_URL, DEFAULT_AVATAR);
        m.put(KEY_MAX_HISTORY, "12");
        m.put(KEY_REPLY_STYLE, DEFAULT_REPLY_STYLE);
        // api_key 不强制落库，优先 yml/env；管理页可写入覆盖
        return m;
    }

    public String getRaw(String key) {
        if (!StringUtils.hasText(key)) return "";
        String v = cache.get(key);
        return v == null ? "" : v;
    }

    public String getOrDefault(String key, String def) {
        String v = getRaw(key);
        return StringUtils.hasText(v) ? v : (def == null ? "" : def);
    }

    public synchronized void putAndPersist(String key, String value) {
        if (!StringUtils.hasText(key)) return;
        String val = value == null ? "" : value;
        AiBotConfig existing = aiBotConfigMapper.selectById(key);
        if (existing == null) {
            AiBotConfig row = new AiBotConfig();
            row.setConfigKey(key);
            row.setConfigValue(val);
            aiBotConfigMapper.insert(row);
        } else {
            existing.setConfigValue(val);
            aiBotConfigMapper.updateById(existing);
        }
        cache.put(key, val);
    }

    public String getDisplayName() {
        return getOrDefault(KEY_DISPLAY_NAME, DEFAULT_DISPLAY_NAME);
    }

    public String getUserAddress() {
        return getOrDefault(KEY_USER_ADDRESS, DEFAULT_USER_ADDRESS);
    }

    public String getAvatarUrl() {
        return getOrDefault(KEY_AVATAR_URL, DEFAULT_AVATAR);
    }

    public String getWelcomeText() {
        return getOrDefault(KEY_WELCOME_TEXT, DEFAULT_WELCOME);
    }

    public String getHeroDesc() {
        return getOrDefault(KEY_HERO_DESC, DEFAULT_HERO_DESC);
    }

    public String getReplyStyleHint() {
        return getOrDefault(KEY_REPLY_STYLE, DEFAULT_REPLY_STYLE);
    }

    public String getSystemPrompt() {
        String base = getOrDefault(KEY_SYSTEM_PROMPT, DEFAULT_SYSTEM_PROMPT);
        String hint = getRaw(KEY_REPLY_STYLE);
        if (StringUtils.hasText(hint) && !base.contains(hint.trim())) {
            return base + "\n\n【回复风格补充】\n" + hint.trim();
        }
        return base;
    }

    public double getTempChat() {
        return parseDouble(getRaw(KEY_TEMP_CHAT), 0.8, 0.0, 2.0);
    }

    public double getTempIntent() {
        return parseDouble(getRaw(KEY_TEMP_INTENT), 0.2, 0.0, 2.0);
    }

    public double getTempRecommend() {
        return parseDouble(getRaw(KEY_TEMP_RECOMMEND), 0.7, 0.0, 2.0);
    }

    public int getMaxHistory() {
        int n = parseInt(getRaw(KEY_MAX_HISTORY), 12, 2, 40);
        // 保证偶数轮（user+assistant）
        if (n % 2 != 0) n++;
        return n;
    }

    public String getModel() {
        String v = getRaw(KEY_MODEL);
        return StringUtils.hasText(v) ? v.trim() : (StringUtils.hasText(ymlModel) ? ymlModel : "deepseek-chat");
    }

    public String getBaseUrl() {
        String v = getRaw(KEY_BASE_URL);
        return StringUtils.hasText(v) ? v.trim() : (StringUtils.hasText(ymlBaseUrl) ? ymlBaseUrl : "https://api.deepseek.com");
    }

    public int getTimeoutSeconds() {
        int n = parseInt(getRaw(KEY_TIMEOUT), ymlTimeoutSeconds > 0 ? ymlTimeoutSeconds : 30, 5, 180);
        return n;
    }

    /** DB 覆盖优先，否则回退 yml/env */
    public String getApiKey() {
        String v = getRaw(KEY_API_KEY);
        if (StringUtils.hasText(v)) return v.trim();
        return ymlApiKey == null ? "" : ymlApiKey.trim();
    }

    public boolean hasApiKey() {
        return StringUtils.hasText(getApiKey());
    }

    @SuppressWarnings("unchecked")
    public List<Map<String, Object>> getQuickButtons() {
        String json = getOrDefault(KEY_QUICK_BUTTONS, DEFAULT_QUICK_BUTTONS_JSON);
        try {
            List<Map<String, Object>> list = objectMapper.readValue(json, new TypeReference<List<Map<String, Object>>>() {});
            if (list == null) return defaultQuickButtons();
            return list;
        } catch (Exception e) {
            log.warn("解析 quick_buttons 失败，使用默认: {}", e.toString());
            return defaultQuickButtons();
        }
    }

    private List<Map<String, Object>> defaultQuickButtons() {
        try {
            return objectMapper.readValue(DEFAULT_QUICK_BUTTONS_JSON, new TypeReference<List<Map<String, Object>>>() {});
        } catch (Exception e) {
            return List.of();
        }
    }

    /** 聊天页公开配置：不含明文 api-key */
    public Map<String, Object> toPublicView() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("displayName", getDisplayName());
        m.put("userAddress", getUserAddress());
        m.put("welcomeText", getWelcomeText());
        m.put("heroDesc", getHeroDesc());
        m.put("avatarUrl", getAvatarUrl());
        m.put("quickButtons", getQuickButtons());
        m.put("maxHistory", getMaxHistory());
        return m;
    }

    /** 管理页完整配置：api-key 脱敏 */
    public Map<String, Object> toAdminView() {
        Map<String, Object> m = toPublicView();
        m.put("systemPrompt", getOrDefault(KEY_SYSTEM_PROMPT, DEFAULT_SYSTEM_PROMPT));
        m.put("replyStyleHint", getReplyStyleHint());
        m.put("tempChat", getTempChat());
        m.put("tempIntent", getTempIntent());
        m.put("tempRecommend", getTempRecommend());
        m.put("model", getModel());
        m.put("baseUrl", getBaseUrl());
        m.put("timeoutSeconds", getTimeoutSeconds());
        m.put("apiKeyMasked", maskApiKey(getApiKey()));
        m.put("apiKeyConfigured", hasApiKey());
        m.put("apiKeySource", StringUtils.hasText(getRaw(KEY_API_KEY)) ? "db" : (StringUtils.hasText(ymlApiKey) ? "yml" : "none"));
        return m;
    }

    /**
     * 保存管理页提交。apiKey 为空或仍为脱敏串时不覆盖。
     */
    public synchronized Map<String, Object> saveFromAdmin(Map<String, Object> body) {
        if (body == null) body = Map.of();
        putText(body, "displayName", KEY_DISPLAY_NAME, 32);
        putText(body, "userAddress", KEY_USER_ADDRESS, 32);
        putText(body, "welcomeText", KEY_WELCOME_TEXT, 2000);
        putText(body, "heroDesc", KEY_HERO_DESC, 500);
        putText(body, "avatarUrl", KEY_AVATAR_URL, 500);
        putText(body, "replyStyleHint", KEY_REPLY_STYLE, 500);
        if (body.containsKey("systemPrompt")) {
            String sp = str(body.get("systemPrompt"));
            if (sp.length() > 20000) sp = sp.substring(0, 20000);
            putAndPersist(KEY_SYSTEM_PROMPT, sp);
        }
        if (body.containsKey("tempChat")) {
            putAndPersist(KEY_TEMP_CHAT, String.valueOf(parseDouble(str(body.get("tempChat")), 0.8, 0.0, 2.0)));
        }
        if (body.containsKey("tempIntent")) {
            putAndPersist(KEY_TEMP_INTENT, String.valueOf(parseDouble(str(body.get("tempIntent")), 0.2, 0.0, 2.0)));
        }
        if (body.containsKey("tempRecommend")) {
            putAndPersist(KEY_TEMP_RECOMMEND, String.valueOf(parseDouble(str(body.get("tempRecommend")), 0.7, 0.0, 2.0)));
        }
        if (body.containsKey("maxHistory")) {
            putAndPersist(KEY_MAX_HISTORY, String.valueOf(parseInt(str(body.get("maxHistory")), 12, 2, 40)));
        }
        if (body.containsKey("model")) {
            String model = str(body.get("model")).trim();
            if (!StringUtils.hasText(model)) model = "deepseek-chat";
            if (model.length() > 64) model = model.substring(0, 64);
            putAndPersist(KEY_MODEL, model);
        }
        if (body.containsKey("baseUrl")) {
            String url = str(body.get("baseUrl")).trim();
            if (!StringUtils.hasText(url)) url = "https://api.deepseek.com";
            if (url.length() > 300) url = url.substring(0, 300);
            putAndPersist(KEY_BASE_URL, url);
        }
        if (body.containsKey("timeoutSeconds")) {
            putAndPersist(KEY_TIMEOUT, String.valueOf(parseInt(str(body.get("timeoutSeconds")), 30, 5, 180)));
        }
        if (body.containsKey("quickButtons")) {
            Object qb = body.get("quickButtons");
            try {
                String json;
                if (qb instanceof String s) {
                    // validate
                    objectMapper.readValue(s, new TypeReference<List<Map<String, Object>>>() {});
                    json = s;
                } else {
                    json = objectMapper.writeValueAsString(qb);
                }
                if (json.length() > 8000) json = json.substring(0, 8000);
                putAndPersist(KEY_QUICK_BUTTONS, json);
            } catch (Exception e) {
                throw new IllegalArgumentException("快捷按钮格式不正确");
            }
        }
        if (body.containsKey("apiKey")) {
            String key = str(body.get("apiKey")).trim();
            if (StringUtils.hasText(key) && !looksMasked(key)) {
                if (key.length() > 200) key = key.substring(0, 200);
                putAndPersist(KEY_API_KEY, key);
            }
            // 空或脱敏：保持原值
        }
        if (body.containsKey("clearApiKey") && Boolean.TRUE.equals(body.get("clearApiKey"))) {
            putAndPersist(KEY_API_KEY, "");
        }
        reloadFromDb();
        return toAdminView();
    }

    private void putText(Map<String, Object> body, String field, String key, int maxLen) {
        if (!body.containsKey(field)) return;
        String v = str(body.get(field));
        if (v.length() > maxLen) v = v.substring(0, maxLen);
        putAndPersist(key, v);
    }

    public static String maskApiKey(String key) {
        if (!StringUtils.hasText(key)) return "";
        String k = key.trim();
        if (k.length() <= 8) return "****";
        return k.substring(0, 3) + "****" + k.substring(k.length() - 4);
    }

    public static boolean looksMasked(String key) {
        return key != null && key.contains("****");
    }

    private static String str(Object o) {
        return o == null ? "" : String.valueOf(o);
    }

    private static double parseDouble(String s, double def, double min, double max) {
        try {
            double v = Double.parseDouble(s == null ? "" : s.trim());
            if (Double.isNaN(v) || Double.isInfinite(v)) return def;
            return Math.max(min, Math.min(max, v));
        } catch (Exception e) {
            return def;
        }
    }

    private static int parseInt(String s, int def, int min, int max) {
        try {
            int v = Integer.parseInt(s == null ? "" : s.trim());
            return Math.max(min, Math.min(max, v));
        } catch (Exception e) {
            return def;
        }
    }
}
