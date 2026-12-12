package com.wrt.excel.order.controller;

import com.wrt.excel.order.service.AuthService;
import com.wrt.excel.order.service.FortuneService;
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
 * 今日运势（免费日签；用尽后可用爱心币再摇）
 */
@Slf4j
@RestController
@RequestMapping("/api/fortune")
@RequiredArgsConstructor
public class FortuneController {

    private final FortuneService fortuneService;

    @GetMapping("/today")
    public Map<String, Object> today(HttpSession session) {
        Map<String, Object> result = new HashMap<>();
        try {
            Long userId = AuthService.forceSessionUserId(session, null);
            result.put("code", 200);
            result.put("message", "success");
            result.put("data", fortuneService.today(userId));
        } catch (IllegalArgumentException e) {
            result.put("code", 400);
            result.put("message", e.getMessage());
        } catch (Exception e) {
            log.error("查询今日运势失败", e);
            result.put("code", 500);
            result.put("message", "查询失败");
        }
        return result;
    }

    @PostMapping("/reveal")
    public Map<String, Object> reveal(@RequestBody(required = false) Map<String, Object> body, HttpSession session) {
        Map<String, Object> result = new HashMap<>();
        try {
            Long userId = AuthService.forceSessionUserId(session, null);
            boolean pay = isTruthy(body != null ? body.get("pay") : null);
            Map<String, Object> data = fortuneService.reveal(userId, pay);
            String msg;
            if (Boolean.TRUE.equals(data.get("justRevealed"))) {
                msg = Boolean.TRUE.equals(data.get("paid"))
                        ? ("再摇成功～花了 " + data.get("cost") + " 爱心币")
                        : "运势揭晓啦～";
            } else {
                msg = "今天已经看过啦";
            }
            result.put("code", 200);
            result.put("message", msg);
            result.put("data", data);
        } catch (IllegalStateException e) {
            result.put("code", 401);
            result.put("message", e.getMessage() != null ? e.getMessage() : "请先登录");
        } catch (IllegalArgumentException e) {
            result.put("code", 400);
            result.put("message", e.getMessage());
        } catch (Exception e) {
            log.error("揭晓运势失败", e);
            result.put("code", 500);
            result.put("message", "揭晓失败，请稍后重试");
        }
        return result;
    }

    private static boolean isTruthy(Object v) {
        if (v == null) return false;
        if (v instanceof Boolean b) return b;
        if (v instanceof Number n) return n.intValue() != 0;
        String s = String.valueOf(v).trim();
        return "1".equals(s) || "true".equalsIgnoreCase(s) || "yes".equalsIgnoreCase(s) || "pay".equalsIgnoreCase(s);
    }
}
