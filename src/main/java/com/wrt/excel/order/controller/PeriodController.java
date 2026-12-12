package com.wrt.excel.order.controller;

import com.wrt.excel.order.service.AuthService;
import com.wrt.excel.order.service.PeriodService;
import jakarta.servlet.http.HttpSession;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.HashMap;
import java.util.Map;

/**
 * 生理期小本（家庭一本，双方可改）
 */
@Slf4j
@RestController
@RequestMapping("/api/period")
@RequiredArgsConstructor
public class PeriodController {

    private final PeriodService periodService;

    @GetMapping("/overview")
    public Map<String, Object> overview(@RequestParam(required = false) String yearMonth, HttpSession session) {
        Map<String, Object> result = new HashMap<>();
        try {
            Long uid = AuthService.forceSessionUserId(session, null);
            Long familyId = AuthService.requireFamilyId(session);
            result.put("code", 200);
            result.put("message", "success");
            result.put("data", periodService.overview(familyId, uid, yearMonth));
        } catch (Exception e) {
            log.error("period overview failed", e);
            result.put("code", 500);
            result.put("message", "加载失败");
        }
        return result;
    }

    @PostMapping("/day")
    public Map<String, Object> saveDay(@RequestBody Map<String, Object> body, HttpSession session) {
        Map<String, Object> result = new HashMap<>();
        try {
            Long uid = AuthService.forceSessionUserId(session, null);
            Long familyId = AuthService.requireFamilyId(session);
            result.put("code", 200);
            result.put("message", "已记好～");
            result.put("data", periodService.saveDay(familyId, uid, body == null ? Map.of() : body));
        } catch (IllegalArgumentException e) {
            result.put("code", 400);
            result.put("message", e.getMessage());
        } catch (Exception e) {
            log.error("period save failed", e);
            result.put("code", 500);
            result.put("message", "保存失败");
        }
        return result;
    }

    @DeleteMapping("/day")
    public Map<String, Object> deleteDay(@RequestParam String date, HttpSession session) {
        Map<String, Object> body = new HashMap<>();
        body.put("date", date);
        body.put("action", "clear");
        return saveDay(body, session);
    }

    @PostMapping("/ack-notice")
    public Map<String, Object> ack(HttpSession session) {
        Map<String, Object> result = new HashMap<>();
        try {
            Long uid = AuthService.forceSessionUserId(session, null);
            Long familyId = AuthService.requireFamilyId(session);
            result.put("code", 200);
            result.put("message", "ok");
            result.put("data", periodService.ackNotice(familyId, uid));
        } catch (Exception e) {
            result.put("code", 500);
            result.put("message", "失败");
        }
        return result;
    }

    @PostMapping("/settings")
    public Map<String, Object> settings(@RequestBody Map<String, Object> body, HttpSession session) {
        Map<String, Object> result = new HashMap<>();
        try {
            Long uid = AuthService.forceSessionUserId(session, null);
            Long familyId = AuthService.requireFamilyId(session);
            result.put("code", 200);
            result.put("message", "已保存设置");
            result.put("data", periodService.updateSettings(familyId, uid, body == null ? Map.of() : body));
        } catch (Exception e) {
            log.error("period settings failed", e);
            result.put("code", 500);
            result.put("message", "设置失败");
        }
        return result;
    }

    @GetMapping("/friendly-tip")
    public Map<String, Object> friendlyTip(HttpSession session) {
        Map<String, Object> result = new HashMap<>();
        try {
            AuthService.forceSessionUserId(session, null);
            Long familyId = AuthService.requireFamilyId(session);
            result.put("code", 200);
            result.put("message", "success");
            result.put("data", periodService.friendlyTip(familyId));
        } catch (Exception e) {
            result.put("code", 500);
            result.put("message", "失败");
        }
        return result;
    }
}
