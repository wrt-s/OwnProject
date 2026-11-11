package com.wrt.excel.order.controller;

import com.wrt.excel.order.service.AiBotConfigService;
import com.wrt.excel.system.service.FileUploadService;
import com.wrt.excel.order.service.AuthService;
import com.wrt.excel.system.interfance.OperationLogAnnotation;
import jakarta.servlet.http.HttpSession;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 小布配置：公开展示给聊天页；完整读写仅做餐方 CHEF。
 */
@Slf4j
@RestController
@RequestMapping("/api/ai")
@CrossOrigin(origins = "*")
@RequiredArgsConstructor
public class AiBotConfigController {

    private final AiBotConfigService aiBotConfigService;
    private final FileUploadService fileUploadService;

    /**
     * 聊天页拉取展示配置（需登录；不含 api-key 明文）
     */
    @GetMapping("/config")
    public Map<String, Object> publicConfig(HttpSession session) {
        Map<String, Object> result = new LinkedHashMap<>();
        try {
            AuthService.requireSessionUserId(session);
            result.put("code", 200);
            result.put("message", "ok");
            result.put("data", aiBotConfigService.toPublicView());
        } catch (Exception e) {
            result.put("code", 401);
            result.put("message", e.getMessage() == null ? "请先登录" : e.getMessage());
        }
        return result;
    }

    /**
     * 管理页读取完整配置（拦截器要求 CHEF；此处再兜底）
     */
    @GetMapping("/settings")
    public Map<String, Object> getSettings(HttpSession session) {
        Map<String, Object> result = new LinkedHashMap<>();
        try {
            AuthService.requireSessionUserId(session);
            if (!AuthService.isChefSession(session)) {
                result.put("code", 403);
                result.put("message", "仅做餐方可配置小布");
                return result;
            }
            result.put("code", 200);
            result.put("message", "ok");
            result.put("data", aiBotConfigService.toAdminView());
        } catch (Exception e) {
            result.put("code", 500);
            result.put("message", e.getMessage());
        }
        return result;
    }

    /**
     * 保存配置并立刻刷新缓存
     */
    @PutMapping("/settings")
    @OperationLogAnnotation(
            module = "AI小布",
            operationType = "配置",
            description = "保存小布参数",
            recordParams = false,
            recordResult = false
    )
    public Map<String, Object> putSettings(@RequestBody(required = false) Map<String, Object> body,
                                           HttpSession session) {
        Map<String, Object> result = new LinkedHashMap<>();
        try {
            AuthService.requireSessionUserId(session);
            if (!AuthService.isChefSession(session)) {
                result.put("code", 403);
                result.put("message", "仅做餐方可配置小布");
                return result;
            }
            Map<String, Object> saved = aiBotConfigService.saveFromAdmin(body);
            result.put("code", 200);
            result.put("message", "已保存，立即生效");
            result.put("data", saved);
        } catch (IllegalArgumentException e) {
            result.put("code", 400);
            result.put("message", e.getMessage());
        } catch (Exception e) {
            log.error("保存小布配置失败", e);
            result.put("code", 500);
            result.put("message", e.getMessage() == null ? "保存失败" : e.getMessage());
        }
        return result;
    }

    /** 兼容部分前端只用 POST */
    @PostMapping("/settings")
    @OperationLogAnnotation(
            module = "AI小布",
            operationType = "配置",
            description = "保存小布参数",
            recordParams = false,
            recordResult = false
    )
    public Map<String, Object> postSettings(@RequestBody(required = false) Map<String, Object> body,
                                            HttpSession session) {
        return putSettings(body, session);
    }

    /**
     * 上传小布头像（仅 CHEF）；复用 FileUploadService，写入 ai_bot_config.avatar_url 并刷新缓存。
     */
    @PostMapping("/settings/avatar")
    @OperationLogAnnotation(
            module = "AI小布",
            operationType = "上传",
            description = "上传小布头像",
            recordParams = false,
            recordResult = false
    )
    public Map<String, Object> uploadAvatar(@RequestParam("file") MultipartFile file,
                                            HttpSession session) {
        Map<String, Object> result = new LinkedHashMap<>();
        try {
            AuthService.requireSessionUserId(session);
            if (!AuthService.isChefSession(session)) {
                result.put("code", 403);
                result.put("message", "仅做餐方可配置小布");
                return result;
            }
            String url = fileUploadService.uploadImage(file);
            if (url == null || url.isBlank()) {
                result.put("code", 400);
                result.put("message", "头像上传失败");
                return result;
            }
            if (url.length() > 500) {
                url = url.substring(0, 500);
            }
            aiBotConfigService.putAndPersist(AiBotConfigService.KEY_AVATAR_URL, url);
            Map<String, Object> data = new LinkedHashMap<>();
            data.put("avatarUrl", url);
            result.put("code", 200);
            result.put("message", "头像已更新");
            result.put("data", data);
        } catch (IllegalArgumentException e) {
            result.put("code", 400);
            result.put("message", e.getMessage());
        } catch (Exception e) {
            log.error("上传小布头像失败", e);
            result.put("code", 500);
            result.put("message", e.getMessage() == null ? "上传失败" : e.getMessage());
        }
        return result;
    }
}
