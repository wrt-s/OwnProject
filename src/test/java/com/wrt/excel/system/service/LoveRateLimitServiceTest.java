package com.wrt.excel.system.service;

import com.wrt.excel.system.config.LoveRateLimitProperties;
import com.wrt.excel.system.exception.RateLimitExceededException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 纯内存计数 / 锁定逻辑，使用可拨动时钟，不访问网络或数据库。
 */
class LoveRateLimitServiceTest {

    private AtomicLong now;
    private LoveRateLimitService service;

    @BeforeEach
    void setUp() {
        now = new AtomicLong(1_700_000_000_000L);
        LoveRateLimitProperties props = new LoveRateLimitProperties();
        service = new LoveRateLimitService(props, now::get);
    }

    @Test
    void phoneAllowsFiveFailuresThenLocksForRestOfWindow() {
        String phone = "13800000000";
        for (int i = 0; i < 5; i++) {
            assertDoesNotThrow(() -> service.assertLoginAllowed(phone, "10.0.0.1"));
            service.recordLoginFailure(phone, "10.0.0.1");
        }
        RateLimitExceededException ex = assertThrows(RateLimitExceededException.class,
                () -> service.assertLoginAllowed(phone, "10.0.0.1"));
        assertEquals(429, ex.getStatus());
        assertTrue(ex.getMessage().startsWith("尝试次数过多，请 "));
        assertTrue(ex.getMessage().endsWith(" 分钟后再试"));
        assertFalse(ex.getMessage().contains("账号"));
        assertFalse(ex.getMessage().contains("密码"));
        assertTrue(ex.getRetryAfterSeconds() > 0 && ex.getRetryAfterSeconds() <= 10 * 60);
    }

    @Test
    void successfulLoginClearsPhoneFailuresButIpRemains() {
        String phone = "13800000000";
        for (int i = 0; i < 5; i++) {
            service.recordLoginFailure(phone, "10.0.0.8");
        }
        assertThrows(RateLimitExceededException.class, () -> service.assertLoginAllowed(phone, "10.0.0.8"));
        service.recordLoginSuccess(phone);
        assertDoesNotThrow(() -> service.assertLoginAllowed(phone, "10.0.0.8"));

        // IP 计数保留：再记 15 次（先前已 5 次）后该 IP 应被锁，但不波及其他 IP
        for (int i = 0; i < 15; i++) {
            service.recordLoginFailure("13900000000", "10.0.0.8");
        }
        RateLimitExceededException ipLock = assertThrows(RateLimitExceededException.class,
                () -> service.assertLoginAllowed("13700000000", "10.0.0.8"));
        assertTrue(ipLock.getMessage().contains("尝试次数过多"));
        assertDoesNotThrow(() -> service.assertLoginAllowed("13700000000", "10.0.0.9"));
    }

    @Test
    void lockExpiresWhenOldestFailureLeavesTheWindow() {
        String phone = "13800000001";
        for (int i = 0; i < 5; i++) {
            service.recordLoginFailure(phone, "10.0.0.2");
        }
        assertThrows(RateLimitExceededException.class, () -> service.assertLoginAllowed(phone, "10.0.0.2"));
        // 被拒绝时不得再记失败，否则窗口会被续期
        assertThrows(RateLimitExceededException.class, () -> service.assertLoginAllowed(phone, "10.0.0.2"));

        now.addAndGet(10 * 60_000L);
        assertDoesNotThrow(() -> service.assertLoginAllowed(phone, "10.0.0.2"));
    }

    @Test
    void chatAllowsTwentyPerMinuteThenBlocksWithoutCountingTheRejectedCall() {
        Long userId = 7L;
        for (int i = 0; i < 20; i++) {
            assertDoesNotThrow(() -> service.assertChatAllowed(userId, "10.0.0.3"));
        }
        RateLimitExceededException ex = assertThrows(RateLimitExceededException.class,
                () -> service.assertChatAllowed(userId, "10.0.0.3"));
        assertEquals("说得有点快啦，稍等一会儿再聊～", ex.getMessage());
        now.addAndGet(60_000L);
        assertDoesNotThrow(() -> service.assertChatAllowed(userId, "10.0.0.3"));
    }

    @Test
    void chatHourCapAppliesEvenWhenPerMinuteWouldAllow() {
        Long userId = 8L;
        for (int burst = 0; burst < 4; burst++) {
            for (int i = 0; i < 20; i++) {
                assertDoesNotThrow(() -> service.assertChatAllowed(userId, "10.0.0.4"));
            }
            if (burst < 3) {
                now.addAndGet(60_000L);
            }
        }
        // 已用 80 次 / 小时，下一分钟窗口虽已空出，小时上限仍应拦截
        now.addAndGet(60_000L);
        RateLimitExceededException ex = assertThrows(RateLimitExceededException.class,
                () -> service.assertChatAllowed(userId, "10.0.0.4"));
        assertEquals("说得有点快啦，稍等一会儿再聊～", ex.getMessage());
    }

    @Test
    void unauthenticatedChatIsLimitedByIpIndependentlyOfUsers() {
        for (int i = 0; i < 20; i++) {
            assertDoesNotThrow(() -> service.assertChatAllowed(null, "10.0.0.5"));
        }
        assertThrows(RateLimitExceededException.class, () -> service.assertChatAllowed(null, "10.0.0.5"));
        assertDoesNotThrow(() -> service.assertChatAllowed(null, "10.0.0.6"));
        assertDoesNotThrow(() -> service.assertChatAllowed(9L, "10.0.0.5"));
    }

    @Test
    void registerAllowsFivePerMinuteThenBlocksThatIpOnly() {
        String ip = "10.0.1.1";
        for (int i = 0; i < 5; i++) {
            assertDoesNotThrow(() -> service.assertRegisterAllowed(ip, ip));
        }
        RateLimitExceededException ex = assertThrows(RateLimitExceededException.class,
                () -> service.assertRegisterAllowed(ip, ip));
        assertEquals(429, ex.getStatus());
        assertTrue(ex.getMessage().contains("秒后再试"), "分钟窗口应提示秒级等待: " + ex.getMessage());
        assertTrue(ex.getRetryAfterSeconds() > 0 && ex.getRetryAfterSeconds() <= 60);

        // 其他 IP 不受影响
        assertDoesNotThrow(() -> service.assertRegisterAllowed("10.0.1.2", "10.0.1.2"));

        // 一分钟窗口滑过后恢复
        now.addAndGet(60_000L);
        assertDoesNotThrow(() -> service.assertRegisterAllowed(ip, ip));
    }

    @Test
    void registerStillBlockedByHourAndDayCaps() {
        String ip = "10.0.2.1";
        // 每分钟 5 次，连打 4 分钟共 20 次，恰好用满小时额度
        for (int minute = 0; minute < 4; minute++) {
            for (int i = 0; i < 5; i++) {
                service.assertRegisterAllowed(ip, ip);
            }
            now.addAndGet(60_000L);
        }
        RateLimitExceededException hourly = assertThrows(RateLimitExceededException.class,
                () -> service.assertRegisterAllowed(ip, ip));
        assertTrue(hourly.getMessage().contains("分钟后再试"), "小时窗口应提示分钟级等待: " + hourly.getMessage());

        // 一小时整窗滑出后，小时额度恢复；但当天累计 20 次，日额度仍有 40 次空间
        now.addAndGet(60 * 60_000L);
        assertDoesNotThrow(() -> service.assertRegisterAllowed(ip, ip));
    }

    @Test
    void forgedForwardedForCannotBypassRegisterLimit() {
        String realIp = "10.0.3.9";
        for (int i = 0; i < 5; i++) {
            // 每次伪造不同的 X-Forwarded-For
            final int n = i;
            assertDoesNotThrow(() -> service.assertRegisterAllowed(realIp, "1.2.3." + n));
        }
        RateLimitExceededException ex = assertThrows(RateLimitExceededException.class,
                () -> service.assertRegisterAllowed(realIp, "9.9.9.9"));
        assertTrue(ex.getMessage().contains("频繁"));
    }
}
