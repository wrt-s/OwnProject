package com.wrt.excel.order.util;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;

/**
 * 业务「今天 / 现在」统一用 Asia/Shanghai，与 {@code TodoService.ZONE} 一致。
 */
public final class LoveZone {

    public static final ZoneId SHANGHAI = ZoneId.of("Asia/Shanghai");

    private LoveZone() {
    }

    public static LocalDate today() {
        return LocalDate.now(SHANGHAI);
    }

    public static LocalDateTime now() {
        return LocalDateTime.now(SHANGHAI);
    }
}
