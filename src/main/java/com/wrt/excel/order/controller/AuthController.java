package com.wrt.excel.order.controller;

import com.wrt.excel.order.dto.LoginRequest;
import com.wrt.excel.order.dto.RegisterRequest;
import com.wrt.excel.order.entity.OperationLog;
import com.wrt.excel.order.entity.User;
import com.wrt.excel.order.service.AuthService;
import com.wrt.excel.order.service.RememberMeService;
import com.wrt.excel.order.service.OnlineUserService;
import com.wrt.excel.order.service.OperationLogService;
import com.wrt.excel.order.util.ClientIp;
import com.wrt.excel.system.exception.RateLimitExceededException;
import com.wrt.excel.system.service.LoveRateLimitService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.Map;

/**
 * 登录 / 登出 / 当前用户（写入登录日志）
 */
@Slf4j
@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
public class AuthController {

    private final AuthService authService;
    private final OperationLogService operationLogService;
    private final OnlineUserService onlineUserService;
    private final RememberMeService rememberMeService;
    private final LoveRateLimitService loveRateLimitService;

    @PostMapping("/login")
    public Map<String, Object> login(@RequestBody LoginRequest req,
                                     HttpSession session,
                                     HttpServletRequest request,
                                     HttpServletResponse response) {
        Map<String, Object> result = new HashMap<>();
        String phone = req != null ? req.getPhone() : null;
        String ip = clientIp(request);
        long t0 = System.currentTimeMillis();
        try {
            loveRateLimitService.assertLoginAllowed(phone, ip);
            User user = authService.login(phone, req != null ? req.getPassword() : null, session);
            loveRateLimitService.recordLoginSuccess(phone);
            boolean remember = req == null || req.getRememberMe() == null || Boolean.TRUE.equals(req.getRememberMe());
            authService.applySessionTtl(session, remember);
            rememberMeService.issue(response, user.getId(), remember);
            result.put("code", 200);
            result.put("message", "登录成功");
            result.put("data", authService.toPublicProfile(user));

            // 登录成功后立即心跳，便于做餐方看到在线
            try {
                onlineUserService.heartbeat(
                        user.getId(),
                        user.getNickname(),
                        user.normalizedRole(),
                        user.getFamilyId() != null ? user.getFamilyId() : AuthService.DEFAULT_FAMILY_ID,
                        session.getId()
                );
            } catch (Exception ignore) {}

            saveLoginLog(user.getId(), user.getNickname(), "登录", "用户登录成功",
                    "/api/auth/login", "POST", phone, 1, null, ip, System.currentTimeMillis() - t0);
        } catch (RateLimitExceededException e) {
            saveLoginLog(null, phone, "登录失败", "登录失败: 尝试次数过多",
                    "/api/auth/login", "POST", phone, 0, e.getMessage(), ip, System.currentTimeMillis() - t0);
            throw e;
        } catch (IllegalArgumentException e) {
            if (e.getMessage() != null && e.getMessage().contains("手机号或密码错误")) {
                loveRateLimitService.recordLoginFailure(phone, ip);
            }
            result.put("code", 400);
            result.put("message", e.getMessage());
            saveLoginLog(null, phone, "登录失败", "登录失败: " + e.getMessage(),
                    "/api/auth/login", "POST", phone, 0, e.getMessage(), ip, System.currentTimeMillis() - t0);
        } catch (Exception e) {
            log.error("登录失败", e);
            result.put("code", 500);
            result.put("message", "登录失败，请稍后重试");
            saveLoginLog(null, phone, "登录失败", "登录异常",
                    "/api/auth/login", "POST", phone, 0, e.getMessage(), ip, System.currentTimeMillis() - t0);
        }
        return result;
    }

    @PostMapping("/register")
    public Map<String, Object> register(@RequestBody RegisterRequest req,
                                        HttpSession session,
                                        HttpServletRequest request,
                                        HttpServletResponse response) {
        Map<String, Object> result = new HashMap<>();
        String ip = clientIp(request);
        long t0 = System.currentTimeMillis();
        try {
            if (req == null) {
                throw new IllegalArgumentException("请求参数为空");
            }
            // 注册是唯一免登录写库的入口，先按 IP 限流（通过即计数，失败请求也算一次）
            // remoteIp 取 TCP 来源防伪造，ip 为 X-Forwarded-For 解析值，两个维度任一超限都拒绝
            loveRateLimitService.assertRegisterAllowed(request.getRemoteAddr(), ip);
            User user = authService.register(
                    req.getPhone(), req.getPassword(), req.getNickname(),
                    req.getMode(), req.getInviteCode(), req.getFamilyName(), session);
            boolean remember = req.getRememberMe() == null || Boolean.TRUE.equals(req.getRememberMe());
            authService.applySessionTtl(session, remember);
            rememberMeService.issue(response, user.getId(), remember);
            saveLoginLog(user.getId(), user.getNickname(), "注册", "用户注册成功并加入家庭",
                    "/api/auth/register", "POST", req.getPhone(), 1, null, ip,
                    System.currentTimeMillis() - t0);
            result.put("code", 200);
            result.put("message", "注册成功");
            result.put("data", authService.toPublicProfile(user));
        } catch (RateLimitExceededException e) {
            saveLoginLog(null, req != null ? req.getPhone() : null, "注册失败", "注册失败: 提交过于频繁",
                    "/api/auth/register", "POST", req != null ? req.getPhone() : null, 0, e.getMessage(), ip,
                    System.currentTimeMillis() - t0);
            throw e;
        } catch (IllegalArgumentException e) {
            result.put("code", 400);
            result.put("message", e.getMessage());
            saveLoginLog(null, req != null ? req.getPhone() : null, "注册失败", "注册失败: " + e.getMessage(),
                    "/api/auth/register", "POST", req != null ? req.getPhone() : null, 0, e.getMessage(), ip,
                    System.currentTimeMillis() - t0);
        } catch (Exception e) {
            log.error("注册失败", e);
            result.put("code", 500);
            result.put("message", "注册失败，请稍后重试");
            saveLoginLog(null, req != null ? req.getPhone() : null, "注册失败", "注册异常",
                    "/api/auth/register", "POST", req != null ? req.getPhone() : null, 0, e.getMessage(), ip,
                    System.currentTimeMillis() - t0);
        }
        return result;
    }

    @PostMapping("/logout")
    public Map<String, Object> logout(HttpSession session, HttpServletRequest request, HttpServletResponse response) {
        Map<String, Object> result = new HashMap<>();
        String ip = clientIp(request);
        Long userId = null;
        String nickname = null;
        try {
            userId = AuthService.sessionUserId(session);
            Object nick = session.getAttribute(AuthService.SESSION_NICKNAME);
            nickname = nick != null ? String.valueOf(nick) : null;
            if (nickname == null && userId != null) {
                User u = authService.currentUser(session);
                if (u != null) nickname = u.getNickname();
            }
        } catch (Exception ignore) {}

        // 先下发删除「记住我」cookie 的响应头：它不依赖 session，
        // 放在最前面，避免后面下线/失效任一步抛异常时凭证残留在浏览器里。
        rememberMeService.clear(response);
        try {
            if (userId != null) {
                onlineUserService.markOffline(userId);
            }
        } catch (Exception ignored) {
            // 在线状态更新失败不应阻断登出
        }
        try {
            authService.logout(session);
        } catch (Exception ignored) {
            // session 可能已失效
        }

        saveLoginLog(userId, nickname != null ? nickname : "未知", "登出", "用户退出登录",
                "/api/auth/logout", "POST", null, 1, null, ip, 0L);

        result.put("code", 200);
        result.put("message", "已退出登录");
        return result;
    }

    @GetMapping("/me")
    public Map<String, Object> me(HttpSession session) {
        Map<String, Object> result = new HashMap<>();
        User user = authService.currentUser(session);
        if (user == null) {
            result.put("code", 401);
            result.put("message", "未登录");
            return result;
        }
        // 轻量心跳：打开页面时刷新在线
        try {
            onlineUserService.heartbeat(
                    user.getId(),
                    user.getNickname(),
                    user.normalizedRole(),
                    user.getFamilyId() != null ? user.getFamilyId() : AuthService.DEFAULT_FAMILY_ID,
                    session.getId()
            );
        } catch (Exception ignore) {}
        result.put("code", 200);
        result.put("message", "success");
        result.put("data", authService.toPublicProfile(user));
        return result;
    }

    private void saveLoginLog(Long userId, String username, String operationType, String description,
                              String url, String method, String params, int status, String errorMsg,
                              String ip, long costMs) {
        try {
            OperationLog op = new OperationLog();
            op.setUserId(userId);
            op.setUsername(username);
            op.setModule("登录");
            op.setOperationType(operationType);
            op.setDescription(description);
            op.setMethod("AuthController." + ("登出".equals(operationType) ? "logout" : "login"));
            op.setRequestUrl(url);
            op.setRequestMethod(method);
            if (params != null) {
                // 不落密码，只记手机号
                op.setRequestParams("{\"phone\":\"" + params.replace("\"", "") + "\"}");
            }
            op.setIpAddress(ip);
            op.setCostTime(costMs);
            op.setStatus(status);
            op.setErrorMsg(errorMsg);
            op.setOperationTime(LocalDateTime.now());
            op.setCreatedAt(LocalDateTime.now());
            operationLogService.saveLog(op);
        } catch (Exception e) {
            log.warn("写入登录日志失败: {}", e.getMessage());
        }
    }

    private static String clientIp(HttpServletRequest request) {
        return ClientIp.from(request);
    }
}
