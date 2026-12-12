package com.wrt.excel.order.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wrt.excel.order.config.WechatProperties;
import com.wrt.excel.order.util.LoveZone;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestTemplate;

import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

/**
 * WeChat MP test-account: access_token cache + template message push.
 * Failures are logged only; callers must not let exceptions block order flows.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class WechatMpService {

    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final long TOKEN_REFRESH_SKEW_MS = 5 * 60 * 1000L;

    private final WechatProperties props;
    private final ObjectMapper objectMapper;
    private final RestTemplate restTemplate = new RestTemplate();

    private final AtomicReference<CachedToken> cachedToken = new AtomicReference<>();

    public boolean isConfigured() {
        return isAccountConfigured()
                && notBlank(props.getTemplateNewOrder())
                && notBlank(props.getTemplateStatus());
    }

    /** Account credentials + both openids; does not require a specific template. */
    public boolean isAccountConfigured() {
        return props.isEnabled()
                && notBlank(props.getAppId())
                && notBlank(props.getAppSecret())
                && notBlank(props.getChefOpenid())
                && notBlank(props.getOrdererOpenid());
    }

    /** Anniversary WeChat push: does NOT require order templates. */
    public boolean isAnniversaryConfigured() {
        return isAccountConfigured() && notBlank(props.getTemplateAnniversary());
    }

    /** Today-taste invite: blank templateTaste skips quietly. */
    public boolean isTasteConfigured() {
        return isAccountConfigured() && notBlank(props.getTemplateTaste());
    }

    /** Quiz invite: blank templateQuiz skips quietly. */
    public boolean isQuizConfigured() {
        return isAccountConfigured() && notBlank(props.getTemplateQuiz());
    }

    /** Dream share: templateDream, else fall back to templateQuiz. */
    public boolean isDreamConfigured() {
        return isAccountConfigured()
                && (notBlank(props.getTemplateDream()) || notBlank(props.getTemplateQuiz()));
    }

    /** New order -> notify chef (做餐方). */
    public void notifyNewOrder(String orderNo, String userLabel, String dishSummary,
                               String priceText, String remark) {
        if (!isConfigured()) {
            log.debug("WeChat MP not configured, skip new-order template");
            return;
        }
        try {
            Map<String, Object> data = new LinkedHashMap<>();
            data.put("user", kv(safe(userLabel, "点单方")));
            data.put("dish", kv(safe(dishSummary, "-")));
            data.put("price", kv(safe(priceText, "-")));
            data.put("time", kv(now()));
            data.put("remark", kv(safe(remark, "新订单 " + nullToEmpty(orderNo))));
            sendTemplate(props.getChefOpenid(), props.getTemplateNewOrder(), data);
        } catch (Exception e) {
            log.error("WeChat new-order template failed (ignored): {}", e.getMessage());
        }
    }

    /** Status change -> notify orderer; on cancel also notify chef. */
    public void notifyStatusChange(String orderNo, String statusCode, String dishSummary, String remark,
                                   boolean cancelled) {
        if (!isConfigured()) {
            log.debug("WeChat MP not configured, skip status template");
            return;
        }
        try {
            Map<String, Object> data = new LinkedHashMap<>();
            data.put("status", kv(statusText(statusCode)));
            data.put("dish", kv(safe(dishSummary, "-")));
            data.put("time", kv(now()));
            data.put("remark", kv(safe(remark, "订单 " + nullToEmpty(orderNo))));
            sendTemplate(props.getOrdererOpenid(), props.getTemplateStatus(), data);
            if (cancelled && notBlank(props.getChefOpenid())) {
                sendTemplate(props.getChefOpenid(), props.getTemplateStatus(), data);
            }
        } catch (Exception e) {
            log.error("WeChat status template failed (ignored): {}", e.getMessage());
        }
    }

    /**
     * Anniversary reminder -> both chef + orderer (family both care).
     * Template keyword fields (must match MP template exactly):
     *   name   = anniversary name
     *   date   = anniversary date (yyyy-MM-dd)
     *   days   = countdown text (e.g. "还有 3 天" / "今天")
     *   type   = anniversary type
     *   remark = optional description / note
     * Failures are swallowed; blank templateAnniversary skips quietly.
     */
    public void notifyAnniversary(String name, String dateStr, int daysUntil, String type, String description) {
        if (!isAnniversaryConfigured()) {
            log.debug("WeChat MP anniversary template not configured, skip");
            return;
        }
        try {
            String safeName = safe(name, "纪念日");
            String daysText = daysUntil == 0
                    ? "今天"
                    : ("还有 " + daysUntil + " 天");
            String remark = notBlank(description) ? description.trim() : daysText;
            Map<String, Object> data = new LinkedHashMap<>();
            data.put("name", kv(safeName));
            data.put("date", kv(safe(dateStr, "-")));
            data.put("days", kv(daysText));
            data.put("type", kv(safe(type, "custom")));
            data.put("remark", kv(remark));
            String tpl = props.getTemplateAnniversary();
            sendTemplate(props.getChefOpenid(), tpl, data);
            if (!props.getOrdererOpenid().equals(props.getChefOpenid())) {
                sendTemplate(props.getOrdererOpenid(), tpl, data);
            }
        } catch (Exception e) {
            log.error("WeChat anniversary template failed (ignored): {}", e.getMessage());
        }
    }


    /** Todo WeChat push: templateTodo if set, else falls back to anniversary template. */
    public boolean isTodoConfigured() {
        return isAccountConfigured()
                && (notBlank(props.getTemplateTodo()) || notBlank(props.getTemplateAnniversary()));
    }

    /**
     * Todo reminder -> both chef + orderer.
     * Uses templateTodo when configured; otherwise falls back to templateAnniversary.
     * Fields (must match MP template): name/date/days/type/remark.
     */
    public void notifyTodo(String title, String dueDateStr, int daysUntil, String priority, String description) {
        if (!isTodoConfigured()) {
            log.debug("WeChat MP todo template not configured, skip");
            return;
        }
        try {
            String safeName = safe(title, "待办");
            String daysText;
            if (daysUntil < 0) {
                daysText = "已过期 " + (-daysUntil) + " 天";
            } else if (daysUntil == 0) {
                daysText = "今天截止";
            } else {
                daysText = "还有 " + daysUntil + " 天";
            }
            String remark = notBlank(description) ? description.trim() : daysText;
            Map<String, Object> data = new LinkedHashMap<>();
            data.put("name", kv(safeName));
            data.put("date", kv(safe(dueDateStr, "-")));
            data.put("days", kv(daysText));
            data.put("type", kv(safe(priority, "todo")));
            data.put("remark", kv(remark));
            String tpl = notBlank(props.getTemplateTodo())
                    ? props.getTemplateTodo()
                    : props.getTemplateAnniversary();
            log.info("WeChat todo template idTail={} title={}",
                    tpl != null && tpl.length() >= 6 ? tpl.substring(tpl.length() - 6) : "?",
                    safeName);
            sendTemplate(props.getChefOpenid(), tpl, data);
            if (!props.getOrdererOpenid().equals(props.getChefOpenid())) {
                sendTemplate(props.getOrdererOpenid(), tpl, data);
            }
        } catch (Exception e) {
            log.error("WeChat todo template failed (ignored): {}", e.getMessage());
        }
    }

    /**
     * 今日口味邀请 -> 只发给对方。
     * 字段：name / user / time / remark。模板 ID 为空则跳过。
     * 不在消息里揭晓邀请人已选的口味。
     */
    public void notifyTasteInvite(String inviterNickname, boolean sendToChef) {
        if (!isTasteConfigured()) {
            log.debug("WeChat MP taste template not configured, skip");
            return;
        }
        try {
            String user = safe(inviterNickname, "家人");
            Map<String, Object> data = new LinkedHashMap<>();
            data.put("name", kv("今日口味"));
            data.put("user", kv(user));
            data.put("time", kv(now()));
            data.put("remark", kv("来选一个今日口味，选完一起揭晓"));
            String openid = sendToChef ? props.getChefOpenid() : props.getOrdererOpenid();
            log.info("WeChat taste template idTail={} to={}",
                    tail(props.getTemplateTaste()), tail(openid));
            sendTemplate(openid, props.getTemplateTaste(), data, pageUrl("/taste"));
        } catch (Exception e) {
            log.error("WeChat taste template failed (ignored): {}", e.getMessage());
        }
    }

    /**
     * 出题邀请 -> 只发给对方。
     * 字段：name / user / time / remark。模板 ID 为空则跳过。
     * name 为题目标题；不提前揭晓选项或正确答案。
     */
    public void notifyQuizInvite(String questionTitle, String askerNickname, boolean sendToChef, Long quizId) {
        if (!isQuizConfigured()) {
            log.debug("WeChat MP quiz template not configured, skip");
            return;
        }
        try {
            String name = safe(questionTitle, "今晚想吃什么");
            String user = safe(askerNickname, "家人");
            Map<String, Object> data = new LinkedHashMap<>();
            data.put("name", kv(name));
            data.put("user", kv(user));
            data.put("time", kv(now()));
            data.put("remark", kv("点开就能答题，答完双方一起看结果"));
            String path = (quizId != null) ? ("/quiz?id=" + quizId) : "/quiz";
            String openid = sendToChef ? props.getChefOpenid() : props.getOrdererOpenid();
            log.info("WeChat quiz template idTail={} to={}",
                    tail(props.getTemplateQuiz()), tail(openid));
            sendTemplate(openid, props.getTemplateQuiz(), data, pageUrl(path));
        } catch (Exception e) {
            log.error("WeChat quiz template failed (ignored): {}", e.getMessage());
        }
    }

    /**
     * 解梦分享 -> 只发给对方。
     * 字段：name / user / time / remark。优先 templateDream，否则回落 templateQuiz；皆空则跳过。
     */
    /**
     * 生理期预计提醒 -> 双方。
     * 优先使用专用 templatePeriod；未配置时回落 todo/anniversary/dream/quiz。
     * data 同时填充两套字段（date/days/type 与 user/time），微信只渲染模板中声明的字段，
     * 多余字段会被忽略，因此无论模板内容是推荐版还是备选版都能正常显示。
     */
    public void notifyPeriodReminder(String predictedDate, String daysText) {
        if (!isAccountConfigured()) {
            log.debug("WeChat MP not configured, skip period reminder");
            return;
        }
        try {
            String tpl = firstTemplate(
                    props.getTemplatePeriod(),
                    props.getTemplateTodo(),
                    props.getTemplateAnniversary(),
                    props.getTemplateDream(),
                    props.getTemplateQuiz());
            if (!notBlank(tpl)) {
                log.debug("WeChat MP no template for period reminder, skip");
                return;
            }
            boolean dedicated = notBlank(props.getTemplatePeriod()) && tpl.equals(props.getTemplatePeriod());
            boolean anniStyle = dedicated
                    || tpl.equals(props.getTemplateTodo())
                    || tpl.equals(props.getTemplateAnniversary());

            Map<String, Object> data = new LinkedHashMap<>();
            data.put("name", kv("生理期提醒"));
            data.put("remark", kv(anniStyle
                    ? "记一下日历，互相照顾一下～"
                    : safe(daysText, "临近") + " · 打开生理期小本看看"));
            // 推荐版字段（todo/anniversary/专用模板）
            data.put("date", kv(safe(predictedDate, "-")));
            data.put("days", kv(safe(daysText, "临近")));
            data.put("type", kv("period"));
            // 备选版字段（dream/quiz 风格）
            data.put("user", kv("布布大厨"));
            data.put("time", kv(now()));

            sendTemplate(props.getChefOpenid(), tpl, data, pageUrl("/period"));
            if (!props.getOrdererOpenid().equals(props.getChefOpenid())) {
                sendTemplate(props.getOrdererOpenid(), tpl, data, pageUrl("/period"));
            }
        } catch (Exception e) {
            log.error("WeChat period reminder failed (ignored): {}", e.getMessage());
        }
    }

    private String firstTemplate(String... ids) {
        if (ids == null) return null;
        for (String id : ids) {
            if (notBlank(id)) return id;
        }
        return null;
    }

    public void notifyDreamShare(String sharerNickname, boolean sendToChef, Long dreamId) {
        if (!isDreamConfigured()) {
            log.debug("WeChat MP dream template not configured, skip");
            return;
        }
        try {
            String templateId = notBlank(props.getTemplateDream())
                    ? props.getTemplateDream()
                    : props.getTemplateQuiz();
            String user = safe(sharerNickname, "家人");
            Map<String, Object> data = new LinkedHashMap<>();
            data.put("name", kv("布布解梦"));
            data.put("user", kv(user));
            data.put("time", kv(now()));
            data.put("remark", kv("对方发来一段梦话，点开就能看"));
            String path = (dreamId != null) ? ("/dream?shared=" + dreamId) : "/dream";
            String openid = sendToChef ? props.getChefOpenid() : props.getOrdererOpenid();
            log.info("WeChat dream template idTail={} to={}", tail(templateId), tail(openid));
            sendTemplate(openid, templateId, data, pageUrl(path));
        } catch (Exception e) {
            log.error("WeChat dream template failed (ignored): {}", e.getMessage());
        }
    }

    public String statusText(String status) {
        if (status == null) return "未知";
        switch (status.trim().toLowerCase()) {
            case "pending":
            case "confirmed":
            case "received":
                return "待接单";
            case "cooking":
            case "preparing":
                return "制作中";
            case "ready":
            case "delivered":
                return "待取餐";
            case "completed":
                return "已完成";
            case "cancelled":
            case "canceled":
                return "已取消";
            default:
                return status;
        }
    }

    private void sendTemplate(String openid, String templateId, Map<String, Object> data) throws Exception {
        sendTemplate(openid, templateId, data, null);
    }

    private void sendTemplate(String openid, String templateId, Map<String, Object> data, String jumpUrl)
            throws Exception {
        String accessToken = getAccessToken();
        String url = "https://api.weixin.qq.com/cgi-bin/message/template/send?access_token=" + accessToken;
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("touser", openid);
        body.put("template_id", templateId);
        if (notBlank(jumpUrl)) {
            body.put("url", jumpUrl);
        }
        body.put("data", data);

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        HttpEntity<String> entity = new HttpEntity<>(objectMapper.writeValueAsString(body), headers);
        ResponseEntity<String> resp = restTemplate.postForEntity(url, entity, String.class);
        String respBody = resp.getBody();
        JsonNode node = objectMapper.readTree(respBody == null ? "{}" : respBody);
        int errcode = node.path("errcode").asInt(0);
        if (errcode == 40001 || errcode == 42001) {
            cachedToken.set(null);
            accessToken = getAccessToken();
            url = "https://api.weixin.qq.com/cgi-bin/message/template/send?access_token=" + accessToken;
            resp = restTemplate.postForEntity(url, entity, String.class);
            respBody = resp.getBody();
            node = objectMapper.readTree(respBody == null ? "{}" : respBody);
            errcode = node.path("errcode").asInt(0);
        }
        if (errcode != 0) {
            log.warn("WeChat template send failed errcode={} errmsg={} openidTail={}",
                    errcode, node.path("errmsg").asText(""), tail(openid));
        } else {
            log.info("WeChat template sent ok msgid={} openidTail={}",
                    node.path("msgid").asText(""), tail(openid));
        }
    }

    private synchronized String getAccessToken() throws Exception {
        CachedToken cur = cachedToken.get();
        long nowMs = System.currentTimeMillis();
        if (cur != null && cur.expireAtMs - TOKEN_REFRESH_SKEW_MS > nowMs && notBlank(cur.token)) {
            return cur.token;
        }
        if (!notBlank(props.getAppId()) || !notBlank(props.getAppSecret())) {
            throw new IllegalStateException("WeChat appId/appSecret missing");
        }
        String url = "https://api.weixin.qq.com/cgi-bin/token?grant_type=client_credential"
                + "&appid=" + props.getAppId()
                + "&secret=" + props.getAppSecret();
        ResponseEntity<String> resp = restTemplate.getForEntity(url, String.class);
        JsonNode node = objectMapper.readTree(resp.getBody() == null ? "{}" : resp.getBody());
        if (node.has("errcode") && node.get("errcode").asInt() != 0) {
            throw new IllegalStateException("getAccessToken failed: " + node.path("errmsg").asText());
        }
        String token = node.path("access_token").asText(null);
        int expiresIn = node.path("expires_in").asInt(7200);
        if (!notBlank(token)) {
            throw new IllegalStateException("empty access_token");
        }
        cachedToken.set(new CachedToken(token, nowMs + expiresIn * 1000L));
        log.info("WeChat access_token refreshed, expiresIn={}s", expiresIn);
        return token;
    }

    /** Public page URL for template jumps; blank pageBaseUrl returns null (template sent without url). */
    private String pageUrl(String path) {
        String base = props.getPageBaseUrl();
        if (!notBlank(base)) {
            return null;
        }
        String b = base.trim();
        while (b.endsWith("/")) {
            b = b.substring(0, b.length() - 1);
        }
        String p = (path == null || path.isBlank()) ? "/" : path.trim();
        if (!p.startsWith("/")) {
            p = "/" + p;
        }
        return b + p;
    }

    private static Map<String, String> kv(String value) {
        Map<String, String> m = new LinkedHashMap<>();
        String v = value == null ? "" : value;
        if (v.length() > 200) {
            v = v.substring(0, 197) + "...";
        }
        m.put("value", v);
        return m;
    }

    private static String now() {
        return LoveZone.now().format(TIME_FMT);
    }

    private static boolean notBlank(String s) {
        return s != null && !s.isBlank();
    }

    private static String nullToEmpty(String s) {
        return s == null ? "" : s;
    }

    private static String safe(String s, String fallback) {
        return notBlank(s) ? s.trim() : fallback;
    }

    private static String tail(String openid) {
        if (!notBlank(openid) || openid.length() < 6) return "?";
        return openid.substring(openid.length() - 6);
    }

    private static final class CachedToken {
        final String token;
        final long expireAtMs;
        CachedToken(String token, long expireAtMs) {
            this.token = token;
            this.expireAtMs = expireAtMs;
        }
    }
}
