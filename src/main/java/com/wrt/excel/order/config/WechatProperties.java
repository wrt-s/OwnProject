package com.wrt.excel.order.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * WeChat MP test-account config (secrets via ENV).
 */
@Data
@Component
@ConfigurationProperties(prefix = "wechat")
public class WechatProperties {
    private boolean enabled = true;
    private String appId = "";
    private String appSecret = "";
    private String token = "";
    private String chefOpenid = "";
    private String ordererOpenid = "";
    private String templateNewOrder = "";
    private String templateStatus = "";
    /** Optional; blank = skip anniversary WeChat push (ServerChan/AppNotify still run). */
    private String templateAnniversary = "";
    /** Optional todo template; blank falls back to templateAnniversary. */
    private String templateTodo = "";
    /** Optional today-taste invite template; blank = skip WeChat push (in-app popup still runs). */
    private String templateTaste = "";
    /** Optional quiz invite template; blank = skip WeChat push (in-app popup still runs). */
    private String templateQuiz = "";
    /**
     * Optional public site origin for template jump URLs (e.g. https://example.com).
     * Blank = send the template without a url. Not required in yml; can be set later
     * via wechat.page-base-url / WECHAT_PAGE_BASE_URL.
     */
    private String pageBaseUrl = "";
}
