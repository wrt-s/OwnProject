package com.wrt.excel.order.util;

import jakarta.servlet.http.HttpServletRequest;

/**
 * 与登录日志相同的客户端 IP 解析：优先 X-Forwarded-For，其次 X-Real-IP，最后 remoteAddr。
 */
public final class ClientIp {

    private ClientIp() {}

    public static String from(HttpServletRequest request) {
        if (request == null) return null;
        String ip = request.getHeader("X-Forwarded-For");
        if (ip == null || ip.isEmpty() || "unknown".equalsIgnoreCase(ip)) {
            ip = request.getHeader("X-Real-IP");
        }
        if (ip == null || ip.isEmpty() || "unknown".equalsIgnoreCase(ip)) {
            ip = request.getRemoteAddr();
        }
        if (ip != null && ip.contains(",")) {
            ip = ip.split(",")[0].trim();
        }
        return ip;
    }
}
