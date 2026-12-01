package com.wrt.excel.order.interceptor;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * 页面 HTML 禁止浏览器/WebView 缓存，避免点单方仍看到旧首页（家人位置入口曾被藏在做餐方菜单里）。
 * 静态 css/js/img 与业务上传文件仍走原有缓存，靠版本号更新。
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 30)
public class HtmlNoCacheFilter extends OncePerRequestFilter {

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        String path = request.getRequestURI();
        if (path == null) {
            path = "";
        }
        boolean pageLike = isHtmlPage(path, request.getMethod());
        if (pageLike) {
            applyNoCache(response);
        }
        filterChain.doFilter(request, response);
        if (pageLike || isHtmlContent(response)) {
            applyNoCache(response);
        }
    }

    private static boolean isHtmlPage(String path, String method) {
        if (method != null && !"GET".equalsIgnoreCase(method) && !"HEAD".equalsIgnoreCase(method)) {
            return false;
        }
        if (path.startsWith("/api/")
                || path.startsWith("/css/")
                || path.startsWith("/js/")
                || path.startsWith("/img/")
                || path.startsWith("/images/")
                || path.startsWith("/uploads/")
                || path.startsWith("/actuator")
                || path.equals("/favicon.ico")) {
            return false;
        }
        return true;
    }

    private static boolean isHtmlContent(HttpServletResponse response) {
        String ct = response.getContentType();
        return ct != null && ct.toLowerCase().contains("text/html");
    }

    private static void applyNoCache(HttpServletResponse response) {
        response.setHeader("Cache-Control", "no-store, no-cache, must-revalidate, max-age=0");
        response.setHeader("Pragma", "no-cache");
        response.setDateHeader("Expires", 0);
    }
}
