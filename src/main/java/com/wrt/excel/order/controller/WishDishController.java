package com.wrt.excel.order.controller;

import com.wrt.excel.order.entity.WishDish;
import com.wrt.excel.order.service.AuthService;
import com.wrt.excel.order.service.WishDishService;
import jakarta.servlet.http.HttpSession;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;

import java.util.HashMap;
import java.util.Map;

/**
 * 许愿菜接口。用户身份一律以 Session 为准，忽略客户端 userId。
 */
@Slf4j
@RestController
@RequestMapping("/api/wish")
public class WishDishController {

    @Autowired
    private WishDishService wishDishService;

    @PostMapping("/create")
    public Map<String, Object> create(@RequestBody(required = false) Map<String, Object> body, HttpSession session) {
        Map<String, Object> result = new HashMap<>();
        try {
            if (body == null) body = new HashMap<>();
            Long clientUid = body.get("userId") != null ? Long.valueOf(body.get("userId").toString()) : null;
            Long userId = AuthService.forceSessionUserId(session, clientUid);
            Long familyId = AuthService.requireFamilyId(session);
            Long dishId = toLong(body.get("dishId"));
            String dishName = body.get("dishName") != null ? String.valueOf(body.get("dishName")) : null;
            String remark = body.get("remark") != null ? String.valueOf(body.get("remark")) : null;
            WishDish wish = wishDishService.createWish(userId, familyId, dishId, dishName, remark);
            result.put("code", 200);
            result.put("message", "许愿已送出");
            result.put("data", wish);
        } catch (Exception e) {
            fill(result, e, "许愿失败");
        }
        return result;
    }

    @GetMapping("/mine")
    public Map<String, Object> mine(HttpSession session) {
        Map<String, Object> result = new HashMap<>();
        try {
            Long userId = AuthService.forceSessionUserId(session, null);
            result.put("code", 200);
            result.put("message", "success");
            result.put("data", wishDishService.listMine(userId));
        } catch (Exception e) {
            fill(result, e, "加载失败");
        }
        return result;
    }

    @GetMapping("/family")
    public Map<String, Object> family(HttpSession session) {
        Map<String, Object> result = new HashMap<>();
        try {
            AuthService.forceSessionUserId(session, null);
            Long familyId = AuthService.requireFamilyId(session);
            result.put("code", 200);
            result.put("message", "success");
            result.put("data", wishDishService.listFamily(familyId));
        } catch (Exception e) {
            fill(result, e, "加载失败");
        }
        return result;
    }

    @PostMapping("/{id}/cancel")
    public Map<String, Object> cancel(@PathVariable Long id, HttpSession session) {
        Map<String, Object> result = new HashMap<>();
        try {
            Long userId = AuthService.forceSessionUserId(session, null);
            WishDish wish = wishDishService.cancel(userId, id);
            result.put("code", 200);
            result.put("message", "已取消许愿");
            result.put("data", wish);
        } catch (Exception e) {
            fill(result, e, "取消失败");
        }
        return result;
    }

    @PostMapping("/{id}/accept")
    public Map<String, Object> accept(@PathVariable Long id, HttpSession session) {
        Map<String, Object> result = new HashMap<>();
        try {
            Long userId = AuthService.forceSessionUserId(session, null);
            if (!AuthService.isChefSession(session)) {
                throw new IllegalStateException("只有做餐方可以接单");
            }
            WishDish wish = wishDishService.accept(userId, id);
            result.put("code", 200);
            result.put("message", wish.getOrderId() != null ? "已接单并生成订单" : "已接单（自定义菜，未自动下单）");
            result.put("data", wish);
        } catch (Exception e) {
            fill(result, e, "接单失败");
        }
        return result;
    }

    @PostMapping("/{id}/reject")
    public Map<String, Object> reject(@PathVariable Long id,
                                      @RequestBody(required = false) Map<String, Object> body,
                                      HttpSession session) {
        Map<String, Object> result = new HashMap<>();
        try {
            Long userId = AuthService.forceSessionUserId(session, null);
            if (!AuthService.isChefSession(session)) {
                throw new IllegalStateException("只有做餐方可以拒绝");
            }
            String reason = body != null && body.get("reason") != null ? String.valueOf(body.get("reason")) : null;
            WishDish wish = wishDishService.reject(userId, id, reason);
            result.put("code", 200);
            result.put("message", "已拒绝该许愿");
            result.put("data", wish);
        } catch (Exception e) {
            fill(result, e, "操作失败");
        }
        return result;
    }

    @PostMapping("/{id}/complete")
    public Map<String, Object> complete(@PathVariable Long id, HttpSession session) {
        Map<String, Object> result = new HashMap<>();
        try {
            Long userId = AuthService.forceSessionUserId(session, null);
            if (!AuthService.isChefSession(session)) {
                throw new IllegalStateException("只有做餐方可以标记完成");
            }
            WishDish wish = wishDishService.complete(userId, id);
            result.put("code", 200);
            result.put("message", "已标记完成");
            result.put("data", wish);
        } catch (Exception e) {
            fill(result, e, "操作失败");
        }
        return result;
    }

    private static Long toLong(Object raw) {
        if (raw == null || String.valueOf(raw).isBlank()) return null;
        try {
            long v = Long.parseLong(String.valueOf(raw).trim());
            return v > 0 ? v : null;
        } catch (Exception e) {
            return null;
        }
    }

    private static void fill(Map<String, Object> result, Exception e, String fallback) {
        if (!(e instanceof IllegalArgumentException) && !(e instanceof IllegalStateException)) {
            log.error(fallback, e);
            result.put("code", 500);
            result.put("message", fallback);
        } else {
            result.put("code", 400);
            result.put("message", e.getMessage() != null ? e.getMessage() : fallback);
        }
    }
}
