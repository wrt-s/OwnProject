package com.wrt.excel.order.interceptor;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.wrt.excel.order.service.AuthService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;

/**
 * 简易鉴权：
 * - 公开：登录、隐私政策、静态 css/js/img、App 版本检查、/uploads/apk/**
 * - 需登录：菜品/分类、业务上传图、下单、取消、玩法、币操作等
 * - 做餐方 CHEF：订单状态变更、看板、操作日志、加币、菜品删除/上下架
 * - 点单方 ORDERER：可新增菜品、维护菜品图片与信息；看板返回 403 页面
 * - 家人位置页面与列表/足迹等查看接口仅做餐方（及 ADMIN）；点单方不可进入或查看
 * - POST /api/family-location/report 仍对已登录双方开放，便于做餐方看到对方位置
 */
@Component
@RequiredArgsConstructor
public class AuthInterceptor implements HandlerInterceptor {

    private final ObjectMapper objectMapper;

    /** 完全公开的 API 前缀/路径 */
    private static final Set<String> PUBLIC_EXACT = Set.of(
            "/api/auth/login",
            "/api/auth/register",
            "/api/auth/me",
            "/api/wechat/callback",
            "/api/app/version"
    );

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler)
            throws Exception {
        String path = request.getRequestURI();
        String method = request.getMethod();

        // CORS preflight
        if ("OPTIONS".equalsIgnoreCase(method)) {
            return true;
        }

        // 非 /api：页面必须登录（地址栏跳到 /login）；看板、小布参数仅做餐方
        if (!path.startsWith("/api/")) {
            if (path.equals("/actuator/health") || path.startsWith("/actuator/health/")) {
                return true;
            }
            if (path.startsWith("/actuator")) {
                writeJson(response, 401, "未授权");
                return false;
            }
            // 隐私政策：应用市场上架与用户查阅，须匿名可开
            if (path.equals("/privacy.html")) {
                return true;
            }
            // APK / 版本清单保持可匿名下载；其它业务上传图需登录（401，避免 <img> 被重定向到登录页 HTML）
            if (isPublicApkUpload(path)) {
                return true;
            }
            if (isBusinessUpload(path)) {
                HttpSession uploadSession = request.getSession(false);
                if (uploadSession == null || AuthService.sessionUserId(uploadSession) == null) {
                    writeJson(response, 401, "请先登录");
                    return false;
                }
                return true;
            }
            HttpSession session = request.getSession(false);
            if (session == null || AuthService.sessionUserId(session) == null) {
                String query = request.getQueryString();
                String target = path + (query == null || query.isBlank() ? "" : "?" + query);
                String next = URLEncoder.encode(target, StandardCharsets.UTF_8);
                response.sendRedirect("/login?redirect=" + next);
                return false;
            }
            if (isChefOnlyPage(path) && !AuthService.isChefSession(session)) {
                writeHtmlDenied(response, chefDenyMessage(path));
                return false;
            }
            return true;
        }

        if (isPublicApi(path, method)) {
            return true;
        }

        HttpSession session = request.getSession(false);
        Long userId = session == null ? null : AuthService.sessionUserId(session);
        if (userId == null) {
            writeJson(response, 401, "请先登录");
            return false;
        }

        // 挂到 request，便于 Controller 兜底读取
        request.setAttribute("LOVE_SESSION_USER_ID", userId);
        request.setAttribute("LOVE_SESSION_ROLE", AuthService.sessionRole(session));

        if (requiresChef(path, method) && !AuthService.isChefSession(session)) {
            writeJson(response, 403, chefApiDenyMessage(path));
            return false;
        }

        return true;
    }

    private boolean isPublicApi(String path, String method) {
        if (PUBLIC_EXACT.contains(path)) return true;
        if (path.equals("/api/app/version")) return true;
        if (path.startsWith("/api/wechat/")) return true;
        if (path.equals("/api/auth/logout")) return true; // 允许未登录调用登出

        return false;
    }

    /** App 更新包与 version.json，必须可匿名访问。 */
    private boolean isPublicApkUpload(String path) {
        return path.equals("/uploads/apk") || path.startsWith("/uploads/apk/");
    }

    /** 业务上传图（菜品、头像、心情等），不含 /uploads/apk/。 */
    private boolean isBusinessUpload(String path) {
        return path.equals("/uploads") || path.startsWith("/uploads/");
    }

    /** 看板、小布参数、家人位置页面仅做餐方。点单方不可打开 /family-location。 */
    private boolean isChefOnlyPage(String path) {
        return path.equals("/dashboard") || path.startsWith("/dashboard/")
                || path.equals("/ai-settings") || path.startsWith("/ai-settings/")
                || path.equals("/family-location") || path.startsWith("/family-location/");
    }

    private String chefDenyMessage(String path) {
        if (path.equals("/family-location") || path.startsWith("/family-location/")) {
            return "仅做餐方可查看家人位置";
        }
        if (path.startsWith("/ai-settings")) {
            return "仅做餐方可配置小布参数";
        }
        return "仅做餐方可查看数据看板";
    }

    /** 家人位置查看类接口使用专属提示；其余做餐方接口沿用通用文案。 */
    private String chefApiDenyMessage(String path) {
        if (path.startsWith("/api/family-location/")) {
            return "仅做餐方可查看家人位置";
        }
        return "仅做餐方可以操作";
    }

    private boolean requiresChef(String path, String method) {
        // 订单状态 & 全量订单 & 看板
        if (path.equals("/api/order/status") || path.equals("/api/order/list")) return true;
        if (path.startsWith("/api/order/dashboard")) return true;

        // 菜品删除/上下架：仅做餐方。新增、改图、更新信息：点单方与做餐方均可（需登录）
        if (isChefOnlyDishWrite(path, method)) return true;

        // 给他人加币仅做餐方
        if (path.equals("/api/coin/add")) {
            return true;
        }

        // 操作日志等后台
        if (path.startsWith("/api/operation-log") || path.startsWith("/api/operationLog")) {
            return true;
        }
        // 全站/家庭统计类接口：收敛为做餐方(CHEF)可查看
        if (path.equals("/api/online/stats") || path.equals("/api/online/count")) {
            return true;
        }
        if (path.endsWith("/stats/global")) {
            return true;
        }
        // 点单方在线状态仅做餐方
        if (path.equals("/api/online/partner") || path.startsWith("/api/online/partner/")) {
            return true;
        }
        // 小布参数管理仅做餐方
        if (path.equals("/api/ai/settings") || path.startsWith("/api/ai/settings/")) {
            return true;
        }
        // 赚币任务：管理/确认仅做餐方
        if (path.equals("/api/reward-task/pending")
                || path.equals("/api/reward-task/confirm")
                || path.equals("/api/reward-task/save")
                || path.equals("/api/reward-task/toggle")
                || path.equals("/api/reward-task/manage/list")
                || path.startsWith("/api/reward-task/manage/")) {
            return true;
        }
        // 家人位置：列表、足迹等查看接口仅做餐方；上报 /report 已登录双方均可，不要做成仅做餐方
        if (path.startsWith("/api/family-location/")) {
            return !path.equals("/api/family-location/report")
                    && !path.startsWith("/api/family-location/report/");
        }
        return false;
    }

    /** 仅做餐方：删除菜品、上下架。新增/更新/上传与清除图片对点单方开放。 */
    private boolean isChefOnlyDishWrite(String path, String method) {
        if (method == null || "GET".equalsIgnoreCase(method) || "HEAD".equalsIgnoreCase(method)) {
            return false;
        }
        return path.equals("/api/dish/toggleSoldOut")
                || path.startsWith("/api/dish/delete/");
    }
    private void writeHtmlDenied(HttpServletResponse response, String message) throws IOException {
        response.setStatus(403);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.setContentType("text/html;charset=UTF-8");
        String safe = message == null ? "无权访问" : message.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
        response.getWriter().write("""
                <!DOCTYPE html><html lang="zh-CN"><head><meta charset="UTF-8">
                <meta name="viewport" content="width=device-width,initial-scale=1">
                <title>无权访问 · Love</title>
                <style>
                body{margin:0;min-height:100vh;display:flex;align-items:center;justify-content:center;
                background:#FCE8EE;color:#2C292A;font-family:-apple-system,BlinkMacSystemFont,"PingFang SC",sans-serif}
                .card{background:#fff;border:1px solid #F3D5DC;border-radius:18px;padding:28px 22px;max-width:360px;text-align:center}
                h1{font-size:18px;margin:8px 0} p{font-size:14px;line-height:1.5;color:#6b6466}
                a{display:inline-block;margin-top:16px;background:#E85A7A;color:#fff;text-decoration:none;
                padding:10px 18px;border-radius:999px;font-weight:700}
                </style></head><body><div class="card"><div style="font-size:40px">🚫</div>
                <h1>无权访问</h1><p>%s</p><a href="/">返回首页</a></div></body></html>
                """.formatted(safe));
    }

    private void writeJson(HttpServletResponse response, int code, String message) throws Exception {
        response.setStatus(code == 401 ? 401 : (code == 403 ? 403 : 200));
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        Map<String, Object> body = new HashMap<>();
        body.put("code", code);
        body.put("message", message);
        response.getWriter().write(objectMapper.writeValueAsString(body));
    }
}
