package com.wrt.excel.order.controller;

import com.wrt.excel.order.service.AuthService;
import com.wrt.excel.order.service.QuizService;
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
 * 给对方出题
 */
@Slf4j
@RestController
@RequestMapping("/api/quiz")
@RequiredArgsConstructor
public class QuizController {

    private final QuizService quizService;

    @GetMapping("/overview")
    public Map<String, Object> overview(@RequestParam(defaultValue = "10") int limit, HttpSession session) {
        return ok(quizService.overview(AuthService.forceSessionUserId(session, null), limit));
    }

    @GetMapping("/{id}")
    public Map<String, Object> detail(@PathVariable Long id, HttpSession session) {
        Map<String, Object> result = new HashMap<>();
        try {
            result.put("code", 200);
            result.put("message", "success");
            result.put("data", quizService.detail(AuthService.forceSessionUserId(session, null), id));
        } catch (IllegalArgumentException e) {
            result.put("code", 400);
            result.put("message", e.getMessage());
        } catch (Exception e) {
            log.error("获取题目失败", e);
            result.put("code", 500);
            result.put("message", "获取失败");
        }
        return result;
    }

    @PostMapping("/create")
    public Map<String, Object> create(@RequestBody Map<String, Object> body, HttpSession session) {
        Map<String, Object> result = new HashMap<>();
        try {
            Long userId = AuthService.forceSessionUserId(session, null);
            String title = str(body, "title");
            String correct = firstStr(body, "correctOption", "correct", "answer");
            List<String> options = readOptions(body);
            Map<String, Object> data = quizService.create(userId, title, options, correct);
            result.put("code", 200);
            result.put("message", data.get("message"));
            result.put("data", data);
        } catch (IllegalArgumentException e) {
            result.put("code", 400);
            result.put("message", e.getMessage());
        } catch (Exception e) {
            log.error("出题失败", e);
            result.put("code", 500);
            result.put("message", "出题失败");
        }
        return result;
    }

    @PostMapping("/answer")
    public Map<String, Object> answer(@RequestBody Map<String, Object> body, HttpSession session) {
        Map<String, Object> result = new HashMap<>();
        try {
            Long userId = AuthService.forceSessionUserId(session, null);
            Long id = asLong(body == null ? null : body.get("id"));
            String option = firstStr(body, "option", "answerOption", "answer");
            Map<String, Object> data = quizService.answer(userId, id, option);
            result.put("code", 200);
            result.put("message", data.get("message"));
            result.put("data", data);
        } catch (IllegalArgumentException e) {
            result.put("code", 400);
            result.put("message", e.getMessage());
        } catch (Exception e) {
            log.error("答题失败", e);
            result.put("code", 500);
            result.put("message", "答题失败");
        }
        return result;
    }


    @PostMapping("/remind")
    public Map<String, Object> remind(@RequestBody(required = false) Map<String, Object> body, HttpSession session) {
        Map<String, Object> result = new HashMap<>();
        try {
            Long userId = AuthService.forceSessionUserId(session, null);
            Long id = asLong(body == null ? null : body.get("id"));
            Map<String, Object> data = quizService.remind(userId, id);
            result.put("code", 200);
            result.put("message", data.get("message"));
            result.put("data", data);
        } catch (IllegalArgumentException e) {
            result.put("code", 400);
            result.put("message", e.getMessage());
        } catch (Exception e) {
            log.error("再次提醒出题失败", e);
            result.put("code", 500);
            result.put("message", "提醒失败");
        }
        return result;
    }

    @GetMapping("/pending-invite")
    public Map<String, Object> pendingInvite(HttpSession session) {
        return ok(quizService.pendingInvite(AuthService.forceSessionUserId(session, null)));
    }

    @PostMapping("/ack-invite")
    public Map<String, Object> ackInvite(@RequestBody(required = false) Map<String, Object> body, HttpSession session) {
        Map<String, Object> result = new HashMap<>();
        try {
            Long userId = AuthService.forceSessionUserId(session, null);
            Long id = asLong(body == null ? null : body.get("id"));
            quizService.ackInvite(userId, id);
            result.put("code", 200);
            result.put("message", "已读");
        } catch (IllegalArgumentException e) {
            result.put("code", 400);
            result.put("message", e.getMessage());
        } catch (Exception e) {
            log.error("标记出题邀请已读失败", e);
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

    private static List<String> readOptions(Map<String, Object> body) {
        List<String> options = new ArrayList<>();
        if (body == null) {
            return options;
        }
        Object raw = body.get("options");
        if (raw instanceof List<?>) {
            for (Object o : (List<?>) raw) {
                options.add(o == null ? "" : o.toString());
            }
            return options;
        }
        for (String key : List.of("optionA", "optionB", "optionC", "optionD", "a", "b", "c", "d")) {
            String v = str(body, key);
            if (v != null) {
                options.add(v);
            }
        }
        return options;
    }

    private static String firstStr(Map<String, Object> body, String... keys) {
        if (body == null) {
            return null;
        }
        for (String key : keys) {
            String v = str(body, key);
            if (v != null && !v.isBlank()) {
                return v;
            }
        }
        return null;
    }

    private static String str(Map<String, Object> body, String key) {
        if (body == null || key == null || !body.containsKey(key) || body.get(key) == null) {
            return null;
        }
        return body.get(key).toString();
    }

    private static Long asLong(Object raw) {
        if (raw == null || raw.toString().isBlank()) {
            return null;
        }
        return Long.valueOf(raw.toString().trim());
    }
}
