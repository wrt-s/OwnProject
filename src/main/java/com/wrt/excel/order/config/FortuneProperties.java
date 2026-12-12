package com.wrt.excel.order.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 今日运势：免费日签 + 加次花费。
 */
@Data
@Component
@ConfigurationProperties(prefix = "love.fortune")
public class FortuneProperties {

    /** 免费额度用尽后再摇一次的爱心币花费 */
    private int paidCost = 8;
}
