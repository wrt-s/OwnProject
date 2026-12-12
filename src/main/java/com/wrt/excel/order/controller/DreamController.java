package com.wrt.excel.order.controller;

import com.wrt.excel.order.service.AuthService;
import com.wrt.excel.order.service.DreamService;
import jakarta.servlet.http.HttpSession;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 布布解梦
 */
@Slf4j
@RestController
@RequestMapping("/api/dream")
@RequiredArgsConstructor
public class DreamController {

    private final DreamService dreamService;

    @GetMapping("/today")
    public Map<String, Object> today(HttpSession session) {
        return safeGet("查询今日解梦", () -> dreamService.today(AuthService.forceSessionUserId(session, null)));
    }

    @PostMapping("/interpret")
    public Map<String, Object> interpret(@RequestBody Map<String, Object> body, HttpSession session) {
        Map<String, Object> result = new HashMap<>();
        try {
            Long userId = AuthService.forceSessionUserId(session, null);
            String text = body != null && body.get("text") != null ? String.valueOf(body.get("text")) : "";
            List<String> tags = parseTags(body);
            boolean pay = body != null && isTruthy(body.get("pay"));
            Map<String, Object> data = dreamService.interpret(userId, text, tags, pay);
            result.put("code", 200);
            result.put("message", Boolean.TRUE.equals(data.get("paid"))
                    ? ("解梦完成～花了 " + data.get("cost") + " 爱心币")
                    : "解梦完成～");
            result.put("data", data);
        } catch (IllegalArgumentException e) {
            result.put("code", 400);
            result.put("message", e.getMessage());
        } catch (Exception e) {
            log.error("解梦失败", e);
            result.put("code", 500);
            result.put("message", "解梦失败，请稍后重试");
        }
        return result;
    }

    @GetMapping("/history")
    public Map<String, Object> history(@RequestParam(defaultValue = "20") int limit, HttpSession session) {
        return safeGet("查询解梦历史", () -> dreamService.history(AuthService.forceSessionUserId(session, null), limit));
    }

    @GetMapping("/calendar")
    public Map<String, Object> calendar(@RequestParam(required = false) String yearMonth, HttpSession session) {
        return safeGet("查询解梦日历", () -> dreamService.calendar(AuthService.forceSessionUserId(session, null), yearMonth));
    }

    @GetMapping("/tags")
    public Map<String, Object> tags(HttpSession session) {
        // 标签云必须自吞异常：否则 GlobalExceptionHandler 返回 500，前端只显示「加载失败」
        Map<String, Object> result = new HashMap<>();
        try {
            result.put("code", 200);
            result.put("message", "success");
            result.put("data", dreamService.tagCloud(AuthService.forceSessionUserId(session, null)));
        } catch (IllegalStateException e) {
            result.put("code", 401);
            result.put("message", e.getMessage() != null ? e.getMessage() : "请先登录");
            result.put("data", emptyTagCloud());
        } catch (Exception e) {
            log.error("加载解梦标签云失败", e);
            result.put("code", 200);
            result.put("message", "success");
            // 降级为空云，避免整页标签区卡在「加载失败」
            result.put("data", emptyTagCloud());
        }
        return result;
    }

    @PostMapping("/share")
    public Map<String, Object> share(@RequestBody Map<String, Object> body, HttpSession session) {
        Map<String, Object> result = new HashMap<>();
        try {
            Long userId = AuthService.forceSessionUserId(session, null);
            Long id = body != null && body.get("id") != null ? Long.valueOf(body.get("id").toString()) : null;
            Map<String, Object> data = dreamService.share(userId, id);
            result.put("code", 200);
            result.put("message", data.get("message") != null ? String.valueOf(data.get("message")) : "已分享");
            result.put("data", data);
        } catch (IllegalArgumentException e) {
            result.put("code", 400);
            result.put("message", e.getMessage());
        } catch (Exception e) {
            log.error("分享梦话失败", e);
            result.put("code", 500);
            result.put("message", "分享失败");
        }
        return result;
    }

    @GetMapping("/pending-invite")
    public Map<String, Object> pendingInvite(HttpSession session) {
        return safeGet("查询解梦邀请", () -> dreamService.pendingInvite(AuthService.forceSessionUserId(session, null)));
    }

    @PostMapping("/ack-invite")
    public Map<String, Object> ackInvite(@RequestBody(required = false) Map<String, Object> body, HttpSession session) {
        Map<String, Object> result = new HashMap<>();
        try {
            Long userId = AuthService.forceSessionUserId(session, null);
            Long id = body != null && body.get("id") != null ? Long.valueOf(body.get("id").toString()) : null;
            dreamService.ackInvite(userId, id);
            result.put("code", 200);
            result.put("message", "ok");
        } catch (Exception e) {
            result.put("code", 500);
            result.put("message", "ack failed");
        }
        return result;
    }

    @GetMapping("/shared/{id}")
    public Map<String, Object> shared(@PathVariable Long id, HttpSession session) {
        Map<String, Object> result = new HashMap<>();
        try {
            result.put("code", 200);
            result.put("message", "success");
            result.put("data", dreamService.sharedDetail(AuthService.forceSessionUserId(session, null), id));
        } catch (IllegalArgumentException e) {
            result.put("code", 400);
            result.put("message", e.getMessage());
        } catch (Exception e) {
            log.error("读取共享梦话失败", e);
            result.put("code", 500);
            result.put("message", "读取失败");
        }
        return result;
    }

    private Map<String, Object> ok(Object data) {
        Map<String, Object> result = new HashMap<>();
        result.put("code", 200);
        result.put("message", "success");
        result.put("data", data);
        return result;
    }

    private Map<String, Object> safeGet(String action, java.util.concurrent.Callable<Object> loader) {
        Map<String, Object> result = new HashMap<>();
        try {
            result.put("code", 200);
            result.put("message", "success");
            result.put("data", loader.call());
        } catch (IllegalStateException e) {
            result.put("code", 401);
            result.put("message", e.getMessage() != null ? e.getMessage() : "请先登录");
        } catch (IllegalArgumentException e) {
            result.put("code", 400);
            result.put("message", e.getMessage());
        } catch (Exception e) {
            log.error(action + "失败", e);
            result.put("code", 500);
            result.put("message", action + "失败");
        }
        return result;
    }

    private static Map<String, Object> emptyTagCloud() {
        Map<String, Object> data = new HashMap<>();
        data.put("tags", List.of());
        data.put("presetTags", List.of("飞", "吃", "追", "考试", "见到对方", "迷路", "下雨", "回家"));
        return data;
    }

    @SuppressWarnings("unchecked")
    private List<String> parseTags(Map<String, Object> body) {
        List<String> tags = new ArrayList<>();
        if (body == null || body.get("tags") == null) return tags;
        Object raw = body.get("tags");
        if (raw instanceof List<?> list) {
            for (Object o : list) {
                if (o != null) tags.add(String.valueOf(o));
            }
        } else if (raw instanceof String s) {
            for (String p : s.split("[,，]")) {
                if (!p.isBlank()) tags.add(p.trim());
            }
        }
        return tags;
    }

    private static boolean isTruthy(Object v) {
        if (v == null) return false;
        if (v instanceof Boolean b) return b;
        if (v instanceof Number n) return n.intValue() != 0;
        String s = String.valueOf(v).trim();
        return "1".equals(s) || "true".equalsIgnoreCase(s) || "yes".equalsIgnoreCase(s) || "pay".equalsIgnoreCase(s);
    }
}
