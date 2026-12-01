package com.wrt.excel.order.controller;

import com.wrt.excel.order.service.AuthService;
import com.wrt.excel.order.service.TasteService;
import jakarta.servlet.http.HttpSession;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.HashMap;
import java.util.Map;

/**
 * 今日口味
 */
@Slf4j
@RestController
@RequestMapping("/api/taste")
@RequiredArgsConstructor
public class TasteController {

    private final TasteService tasteService;

    @GetMapping("/today")
    public Map<String, Object> today(HttpSession session) {
        return ok(tasteService.today(AuthService.forceSessionUserId(session, null)));
    }

    /** 点单页置顶：双方今日口味相同才返回匹配结果。 */
    @GetMapping("/match-today")
    public Map<String, Object> matchToday(HttpSession session) {
        return ok(tasteService.matchToday(AuthService.forceSessionUserId(session, null)));
    }

    @PostMapping("/submit")
    public Map<String, Object> submit(@RequestBody Map<String, Object> body, HttpSession session) {
        Map<String, Object> result = new HashMap<>();
        try {
            Long userId = AuthService.forceSessionUserId(session, null);
            Object raw = body != null ? body.get("taste") : null;
            Map<String, Object> data = tasteService.submit(userId, raw == null ? null : raw.toString());
            result.put("code", 200);
            result.put("message", data.get("message"));
            result.put("data", data);
        } catch (IllegalArgumentException e) {
            result.put("code", 400);
            result.put("message", e.getMessage());
        } catch (Exception e) {
            log.error("提交今日口味失败", e);
            result.put("code", 500);
            result.put("message", "提交失败");
        }
        return result;
    }


    @PostMapping("/remind")
    public Map<String, Object> remind(HttpSession session) {
        Map<String, Object> result = new HashMap<>();
        try {
            Map<String, Object> data = tasteService.remind(AuthService.forceSessionUserId(session, null));
            result.put("code", 200);
            result.put("message", data.get("message"));
            result.put("data", data);
        } catch (IllegalArgumentException e) {
            result.put("code", 400);
            result.put("message", e.getMessage());
        } catch (Exception e) {
            log.error("再次提醒今日口味失败", e);
            result.put("code", 500);
            result.put("message", "提醒失败");
        }
        return result;
    }

    @GetMapping("/pending-invite")
    public Map<String, Object> pendingInvite(HttpSession session) {
        return ok(tasteService.pendingInvite(AuthService.forceSessionUserId(session, null)));
    }

    @PostMapping("/ack-invite")
    public Map<String, Object> ackInvite(HttpSession session) {
        Map<String, Object> result = new HashMap<>();
        try {
            tasteService.ackInvite(AuthService.forceSessionUserId(session, null));
            result.put("code", 200);
            result.put("message", "已读");
        } catch (IllegalArgumentException e) {
            result.put("code", 400);
            result.put("message", e.getMessage());
        } catch (Exception e) {
            log.error("标记口味邀请已读失败", e);
            result.put("code", 500);
            result.put("message", "标记失败");
        }
        return result;
    }

    private static Map<String, Object> ok(Object data) {
        Map<String, Object> result = new HashMap<>();
        result.put("code", 200);
        result.put("message", "success");
        result.put("data", data);
        return result;
    }
}
