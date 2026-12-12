package com.wrt.excel.order.controller;

import com.wrt.excel.order.entity.FeedingGameRecord;
import com.wrt.excel.order.service.AuthService;
import com.wrt.excel.order.service.FeedingGameService;
import jakarta.servlet.http.HttpSession;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 喂食大作战游戏控制器
 */
@Slf4j
@RestController
@RequestMapping("/api/feeding-game")
public class FeedingGameController {

    @Autowired
    private FeedingGameService feedingGameService;

    @Autowired
    private AuthService authService;

    /**
     * 双方互动概览：对方信息、自己/对方最高分与最近局。
     */
    @GetMapping("/overview")
    public Map<String, Object> overview(@RequestParam(defaultValue = "8") int limit, HttpSession session) {
        Map<String, Object> result = new HashMap<>();
        try {
            Long userId = AuthService.forceSessionUserId(session, null);
            result.put("code", 200);
            result.put("message", "success");
            result.put("data", feedingGameService.getOverview(userId, limit));
        } catch (Exception e) {
            log.error("获取喂食概览失败", e);
            result.put("code", 500);
            result.put("message", e.getMessage());
        }
        return result;
    }

    /**
     * 保存游戏记录。被喂对象由服务端按家庭对方写入，忽略客户端 targetUserId。
     */
    @PostMapping("/save")
    public Map<String, Object> saveGame(@RequestBody Map<String, Object> gameData, HttpSession session) {
        Map<String, Object> result = new HashMap<>();
        try {
            Long clientUid = gameData.get("userId") != null ? Long.valueOf(gameData.get("userId").toString()) : null;
            Long userId = AuthService.forceSessionUserId(session, clientUid);
            FeedingGameRecord record;
            if (isQuickFeed(gameData)) {
                // 一键回喂：仍走本接口，分数由服务端写入，忽略客户端计分
                record = feedingGameService.saveQuickFeed(userId);
                result.put("code", 200);
                result.put("message", "回喂成功");
                result.put("data", record);
                result.put("quickFeed", true);
                return result;
            }
            Integer score = Integer.valueOf(gameData.get("score").toString());
            Integer duration = Integer.valueOf(gameData.get("duration").toString());
            Object foodRaw = gameData.get("foodCount") != null ? gameData.get("foodCount") : gameData.get("eaten");
            if (foodRaw == null) {
                result.put("code", 400);
                result.put("message", "缺少 foodCount/eaten");
                return result;
            }
            Integer foodCount = Integer.valueOf(foodRaw.toString());
            Object darkRaw = gameData.get("darkFoodCount");
            Integer darkFoodCount = darkRaw != null ? Integer.valueOf(darkRaw.toString()) : 0;

            record = new FeedingGameRecord();
            record.setUserId(userId);
            record.setScore(score);
            record.setDuration(duration);
            record.setFoodCount(foodCount);
            record.setDarkFoodCount(darkFoodCount);

            String unlockedEffect = feedingGameService.getUnlockedEffect(score);
            record.setUnlockedEffect(unlockedEffect);

            feedingGameService.saveGameRecord(record);

            result.put("code", 200);
            result.put("message", "游戏记录保存成功");
            result.put("data", record);
        } catch (IllegalArgumentException e) {
            result.put("code", 400);
            result.put("message", e.getMessage());
        } catch (Exception e) {
            log.error("保存游戏记录失败", e);
            result.put("code", 500);
            result.put("message", "保存失败: " + e.getMessage());
        }
        return result;
    }

    @GetMapping("/history/{userId}")
    public Map<String, Object> getHistory(@PathVariable Long userId,
                                          @RequestParam(defaultValue = "10") int limit,
                                          HttpSession session) {
        Map<String, Object> result = new HashMap<>();
        try {
            Long uid = authService.resolveTargetUserId(session, userId);
            List<FeedingGameRecord> history = feedingGameService.getUserGameHistory(uid, limit);
            result.put("code", 200);
            result.put("message", "success");
            result.put("data", history);
        } catch (Exception e) {
            log.error("获取游戏历史失败", e);
            result.put("code", 500);
            result.put("message", e.getMessage());
        }
        return result;
    }

    @GetMapping("/best-score/{userId}")
    public Map<String, Object> getBestScore(@PathVariable Long userId, HttpSession session) {
        Map<String, Object> result = new HashMap<>();
        try {
            Long uid = authService.resolveTargetUserId(session, userId);
            FeedingGameRecord bestRecord = feedingGameService.getUserBestScore(uid);
            result.put("code", 200);
            result.put("message", "success");
            result.put("data", bestRecord);
        } catch (Exception e) {
            log.error("获取最高分失败", e);
            result.put("code", 500);
            result.put("message", e.getMessage());
        }
        return result;
    }

    @GetMapping("/stats/{userId}")
    public Map<String, Object> getStats(@PathVariable Long userId, HttpSession session) {
        Map<String, Object> result = new HashMap<>();
        try {
            Long uid = authService.resolveTargetUserId(session, userId);
            Map<String, Object> stats = feedingGameService.getUserStats(uid);
            result.put("code", 200);
            result.put("message", "success");
            result.put("data", stats);
        } catch (Exception e) {
            log.error("获取统计数据失败", e);
            result.put("code", 500);
            result.put("message", e.getMessage());
        }
        return result;
    }

    /**
     * 当前用户尚未看过的被喂记录（用于打开 App 时弹出「被喂了一口」）。
     */
    @GetMapping("/unread")
    public Map<String, Object> unread(HttpSession session) {
        Map<String, Object> result = new HashMap<>();
        try {
            Long userId = AuthService.forceSessionUserId(session, null);
            List<FeedingGameRecord> items = feedingGameService.listUnreadReceived(userId, 10);
            Map<String, Object> data = new HashMap<>();
            data.put("items", items);
            data.put("record", items.isEmpty() ? null : items.get(0));
            data.put("count", items.size());
            result.put("code", 200);
            result.put("message", "success");
            result.put("data", data);
        } catch (Exception e) {
            log.error("获取未读喂食失败", e);
            result.put("code", 500);
            result.put("message", e.getMessage());
        }
        return result;
    }

    /**
     * 将被喂记录标记为已读/已消费，同一口只提示一次。
     */
    @PostMapping("/ack")
    public Map<String, Object> ack(@RequestBody Map<String, Object> body, HttpSession session) {
        Map<String, Object> result = new HashMap<>();
        try {
            Long userId = AuthService.forceSessionUserId(session, null);
            Object idRaw = body != null ? body.get("id") : null;
            if (idRaw == null) {
                result.put("code", 400);
                result.put("message", "缺少 id");
                return result;
            }
            Long id = Long.valueOf(idRaw.toString());
            feedingGameService.ackReceived(userId, id);
            result.put("code", 200);
            result.put("message", "已读");
        } catch (IllegalArgumentException e) {
            result.put("code", 400);
            result.put("message", e.getMessage());
        } catch (Exception e) {
            log.error("标记喂食已读失败", e);
            result.put("code", 500);
            result.put("message", e.getMessage());
        }
        return result;
    }

    private static boolean isQuickFeed(Map<String, Object> gameData) {
        if (gameData == null) return false;
        Object v = gameData.get("quickFeed");
        if (v == null) v = gameData.get("oneBite");
        if (v == null) return false;
        if (v instanceof Boolean) return (Boolean) v;
        String s = v.toString().trim();
        return "true".equalsIgnoreCase(s) || "1".equals(s) || "yes".equalsIgnoreCase(s);
    }
}
