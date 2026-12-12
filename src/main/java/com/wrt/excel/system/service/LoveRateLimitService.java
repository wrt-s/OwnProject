package com.wrt.excel.system.service;

import com.wrt.excel.system.config.LoveRateLimitProperties;
import com.wrt.excel.system.exception.RateLimitExceededException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongSupplier;

/**
 * 内存滑动窗口限流：登录按失败次数锁定手机号 / IP；小布对话按用户（未登录时按 IP）限制调用频率。
 * 计数在进程重启后重置。时钟可注入，便于单测。
 */
@Slf4j
@Service
public class LoveRateLimitService {

    private static final String LOGIN_PHONE = "login:phone:";
    private static final String LOGIN_IP = "login:ip:";
    private static final String CHAT_USER = "chat:user:";
    private static final String CHAT_IP = "chat:ip:";
    private static final String REGISTER_IP = "register:ip:";

    private final LoveRateLimitProperties properties;
    private final LongSupplier clock;
    private final ConcurrentHashMap<String, ArrayDeque<Long>> windows = new ConcurrentHashMap<>();

    @Autowired
    public LoveRateLimitService(LoveRateLimitProperties properties) {
        this(properties, System::currentTimeMillis);
    }

    LoveRateLimitService(LoveRateLimitProperties properties, LongSupplier clock) {
        this.properties = properties;
        this.clock = clock != null ? clock : System::currentTimeMillis;
    }

    /**
     * 已锁定时在校验密码之前拒绝。不增加失败计数，避免滑动窗口被不断续期。
     */
    public void assertLoginAllowed(String phone, String ip) {
        LoveRateLimitProperties.Login cfg = properties.getLogin();
        long windowMs = minutesToMs(cfg.getWindowMinutes());
        String phoneKey = normalizePhone(phone);
        if (phoneKey != null) {
            Long phoneWait = remainingLockMs(LOGIN_PHONE + phoneKey, cfg.getPhoneMaxFailures(), windowMs);
            if (phoneWait != null) {
                long seconds = msToSecondsCeil(phoneWait);
                log.warn("登录限流触发: scope=phone, wait={}s", seconds);
                throw new RateLimitExceededException(loginLockMessage(seconds), seconds);
            }
        }
        String ipKey = normalizeIp(ip);
        if (ipKey != null) {
            Long ipWait = remainingLockMs(LOGIN_IP + ipKey, cfg.getIpMaxFailures(), windowMs);
            if (ipWait != null) {
                long seconds = msToSecondsCeil(ipWait);
                log.warn("登录限流触发: scope=ip, wait={}s", seconds);
                throw new RateLimitExceededException(loginLockMessage(seconds), seconds);
            }
        }
    }

    /** 登录成功后清除该手机号的失败计数（IP 计数自然过期）。 */
    public void recordLoginSuccess(String phone) {
        String key = normalizePhone(phone);
        if (key == null) return;
        windows.remove(LOGIN_PHONE + key);
    }

    /** 仅记录已提交手机号和密码后的认证失败（账号不存在或密码错误，对外文案已统一）。 */
    public void recordLoginFailure(String phone, String ip) {
        LoveRateLimitProperties.Login cfg = properties.getLogin();
        long windowMs = minutesToMs(cfg.getWindowMinutes());
        String phoneKey = normalizePhone(phone);
        if (phoneKey != null) {
            record(LOGIN_PHONE + phoneKey, windowMs);
        }
        String ipKey = normalizeIp(ip);
        if (ipKey != null) {
            record(LOGIN_IP + ipKey, windowMs);
        }
    }

    /**
     * 小布对话限流。已登录按用户计数（避免同一家庭出口 IP 互相占额度）；
     * 未登录按 IP 使用相同上限，作为拦截器之外的兜底。通过后立即记一次，再调用 DeepSeek。
     */
    public void assertChatAllowed(Long userId, String ip) {
        LoveRateLimitProperties.Chat cfg = properties.getChat();
        String key;
        if (userId != null) {
            key = CHAT_USER + userId;
        } else {
            String ipKey = normalizeIp(ip);
            key = CHAT_IP + (ipKey != null ? ipKey : "unknown");
        }
        long minuteMs = 60_000L;
        long hourMs = 3_600_000L;
        int perMinute = Math.max(1, cfg.getRequestsPerMinute());
        int perHour = Math.max(1, cfg.getRequestsPerHour());

        Long minuteWait = remainingLockMs(key + ":m", perMinute, minuteMs);
        if (minuteWait != null) {
            long seconds = msToSecondsCeil(minuteWait);
            log.warn("小布对话限流触发: scope={}, window=minute, wait={}s", userId != null ? "user" : "ip", seconds);
            throw new RateLimitExceededException("说得有点快啦，稍等一会儿再聊～", seconds);
        }
        Long hourWait = remainingLockMs(key + ":h", perHour, hourMs);
        if (hourWait != null) {
            long seconds = msToSecondsCeil(hourWait);
            log.warn("小布对话限流触发: scope={}, window=hour, wait={}s", userId != null ? "user" : "ip", seconds);
            throw new RateLimitExceededException("说得有点快啦，稍等一会儿再聊～", seconds);
        }
        record(key + ":m", minuteMs);
        record(key + ":h", hourMs);
    }

    /**
     * 注册限流：按来源 IP 分「每分钟 / 每小时 / 每天」三档滑动窗口。
     * 通过校验即计入一次（无论后续注册是否成功），避免无效请求刷爆建表与日志。
     * <p>
     * 同时用两个维度计数，任一超限即拦截：
     * <ul>
     *   <li>remoteIp：TCP 连接来源，客户端无法伪造；</li>
     *   <li>clientIp：X-Forwarded-For / X-Real-IP 解析值，仅在经过代理时有意义。</li>
     * </ul>
     * 线上 80 端口直连容器时没有可信代理，攻击者可随意伪造 X-Forwarded-For，
     * 只用 clientIp 会被逐个伪造头绕过；加上 remoteIp 兜底后这条路堵死。
     * 手机号维度不单独计数：同一手机号重复注册会被唯一性校验拦住。
     */
    public void assertRegisterAllowed(String remoteIp, String clientIp) {
        LoveRateLimitProperties.Register cfg = properties.getRegister();
        List<String> keys = registerKeys(remoteIp, clientIp);
        long minuteMs = 60_000L;
        long hourMs = 3_600_000L;
        long dayMs = 86_400_000L;
        int perMinute = Math.max(1, cfg.getIpMaxPerMinute());
        int perHour = Math.max(1, cfg.getIpMaxPerHour());
        int perDay = Math.max(1, cfg.getIpMaxPerDay());

        for (String key : keys) {
            Long minuteWait = remainingLockMs(key + ":m", perMinute, minuteMs);
            if (minuteWait != null) {
                long seconds = msToSecondsCeil(minuteWait);
                log.warn("注册限流触发: window=minute, wait={}s", seconds);
                throw new RateLimitExceededException(registerLockMessage(seconds), seconds);
            }
            Long hourWait = remainingLockMs(key + ":h", perHour, hourMs);
            if (hourWait != null) {
                long seconds = msToSecondsCeil(hourWait);
                log.warn("注册限流触发: window=hour, wait={}s", seconds);
                throw new RateLimitExceededException(registerLockMessage(seconds), seconds);
            }
            Long dayWait = remainingLockMs(key + ":d", perDay, dayMs);
            if (dayWait != null) {
                long seconds = msToSecondsCeil(dayWait);
                log.warn("注册限流触发: window=day, wait={}s", seconds);
                throw new RateLimitExceededException(registerLockMessage(seconds), seconds);
            }
        }
        // 全部窗口通过，两个维度各记一次
        for (String key : keys) {
            record(key + ":m", minuteMs);
            record(key + ":h", hourMs);
            record(key + ":d", dayMs);
        }
    }

    /** remote / client 两个 key，值为空时归入 unknown 桶，避免无 IP 时完全不限流。 */
    private static List<String> registerKeys(String remoteIp, String clientIp) {
        List<String> keys = new ArrayList<>(2);
        String remote = normalizeIp(remoteIp);
        keys.add(REGISTER_IP + "remote:" + (remote != null ? remote : "unknown"));
        String client = normalizeIp(clientIp);
        if (client != null) {
            String clientKey = REGISTER_IP + "client:" + client;
            if (!keys.contains(clientKey)) {
                keys.add(clientKey);
            }
        }
        return keys;
    }

    static String registerLockMessage(long retryAfterSeconds) {
        if (retryAfterSeconds <= 60) {
            return "操作太频繁了，请 " + Math.max(1L, retryAfterSeconds) + " 秒后再试";
        }
        long minutes = Math.max(1L, (retryAfterSeconds + 59) / 60);
        if (minutes < 60) {
            return "注册太频繁了，请 " + minutes + " 分钟后再试";
        }
        long hours = Math.max(1L, (minutes + 59) / 60);
        return "注册太频繁了，请 " + hours + " 小时后再试";
    }

    static String loginLockMessage(long retryAfterSeconds) {
        long minutes = Math.max(1L, (retryAfterSeconds + 59) / 60);
        return "尝试次数过多，请 " + minutes + " 分钟后再试";
    }

    /**
     * 若当前窗口内事件数已达上限，返回距离最早事件滑出窗口的剩余毫秒；否则返回 null。
     */
    Long remainingLockMs(String key, int max, long windowMs) {
        if (key == null || max <= 0 || windowMs <= 0) return null;
        ArrayDeque<Long> q = windows.get(key);
        if (q == null) return null;
        long now = now();
        long cutoff = now - windowMs;
        synchronized (q) {
            prune(q, cutoff);
            if (q.size() >= max) {
                Long oldest = q.peekFirst();
                if (oldest == null) return null;
                long unlockAt = oldest + windowMs;
                return Math.max(1L, unlockAt - now);
            }
        }
        return null;
    }

    void record(String key, long windowMs) {
        if (key == null || windowMs <= 0) return;
        ArrayDeque<Long> q = windows.computeIfAbsent(key, k -> new ArrayDeque<>());
        long now = now();
        long cutoff = now - windowMs;
        synchronized (q) {
            prune(q, cutoff);
            q.addLast(now);
        }
    }

    private static void prune(ArrayDeque<Long> q, long cutoff) {
        while (!q.isEmpty()) {
            Long first = q.peekFirst();
            if (first == null || first > cutoff) break;
            q.pollFirst();
        }
    }

    private long now() {
        return clock.getAsLong();
    }

    private static long minutesToMs(int minutes) {
        return Math.max(1, minutes) * 60_000L;
    }

    private static long msToSecondsCeil(long ms) {
        return Math.max(1L, (ms + 999) / 1000);
    }

    private static String normalizePhone(String phone) {
        if (!StringUtils.hasText(phone)) return null;
        String t = phone.trim();
        return t.isEmpty() ? null : t;
    }

    private static String normalizeIp(String ip) {
        if (!StringUtils.hasText(ip)) return null;
        String t = ip.trim();
        return t.isEmpty() ? null : t;
    }
}
