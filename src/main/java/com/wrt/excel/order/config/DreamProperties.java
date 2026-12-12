package com.wrt.excel.order.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 布布解梦：AI 开关与日限次。
 */
@Data
@Component
@ConfigurationProperties(prefix = "love.dream")
public class DreamProperties {

    /** 默认关闭；开启后优先 DeepSeek，失败回落规则引擎 */
    private boolean aiEnabled = false;

    /** 每人每天免费次数 */
    private int dailyLimit = 3;

    /** 免费次数用尽后再解一梦的爱心币花费 */
    private int paidCost = 5;
}
