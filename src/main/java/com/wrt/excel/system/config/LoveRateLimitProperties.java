package com.wrt.excel.system.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/**
 * 登录防爆破与小布对话限流（内存计数，单实例 love-app）。
 * 配置前缀：love.rate-limit
 */
@Data
@Configuration
@ConfigurationProperties(prefix = "love.rate-limit")
public class LoveRateLimitProperties {

    private Login login = new Login();
    private Chat chat = new Chat();
    private Register register = new Register();

    @Data
    public static class Login {
        /** 同一手机号在时间窗内允许的失败次数，超出后锁定至窗口结束 */
        private int phoneMaxFailures = 5;
        /** 同一 IP 在时间窗内允许的失败次数，超出后锁定至窗口结束 */
        private int ipMaxFailures = 20;
        /** 失败计数与锁定窗口（分钟） */
        private int windowMinutes = 10;
    }

    @Data
    public static class Chat {
        /** 每个登录用户每分钟最多请求次数 */
        private int requestsPerMinute = 20;
        /** 每个登录用户每小时最多请求次数 */
        private int requestsPerHour = 80;
    }

    /**
     * 注册接口防刷：按来源 IP 做三档窗口限制。
     * 注册本身会创建用户和家庭，是唯一无需登录就能写库的入口，成本最高。
     */
    @Data
    public static class Register {
        /** 同一 IP 每分钟最多提交次数 */
        private int ipMaxPerMinute = 5;
        /** 同一 IP 每小时最多提交次数 */
        private int ipMaxPerHour = 20;
        /** 同一 IP 每天最多提交次数 */
        private int ipMaxPerDay = 60;
    }
}
