package com.wrt.excel.order.controller;

import com.wrt.excel.order.service.GalleryService;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpHeaders;
import org.springframework.web.bind.annotation.*;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

/**
 * 一二布布图库：分页列表 + 图片访问（均需登录，走 AuthInterceptor）。
 */
@Slf4j
@RestController
@RequestMapping("/api/gallery")
@RequiredArgsConstructor
public class GalleryController {

    private final GalleryService galleryService;

    /** 分页列表 */
    @GetMapping("/list")
    public Map<String, Object> list(@RequestParam(defaultValue = "1") int page,
                                    @RequestParam(defaultValue = "24") int size) {
        Map<String, Object> result = new HashMap<>();
        result.put("code", 200);
        result.put("message", "success");
        result.put("data", galleryService.list(page, size));
        return result;
    }

    /** 图库统计 */
    @GetMapping("/stats")
    public Map<String, Object> stats() {
        Map<String, Object> result = new HashMap<>();
        result.put("code", 200);
        Map<String, Object> data = new HashMap<>();
        data.put("total", galleryService.count());
        result.put("data", data);
        return result;
    }

    /** 重新扫描目录（新增/删除图片后调用） */
    @PostMapping("/refresh")
    public Map<String, Object> refresh() {
        Map<String, Object> result = new HashMap<>();
        int count = galleryService.refresh();
        result.put("code", 200);
        result.put("message", "图库已刷新");
        Map<String, Object> data = new HashMap<>();
        data.put("total", count);
        result.put("data", data);
        return result;
    }

    /** 按 id 输出图片二进制；id 来自白名单缓存，防目录穿越 */
    @GetMapping("/image")
    public void image(@RequestParam String id, HttpServletResponse response) {
        Path path = galleryService.resolve(id);
        if (path == null || !Files.isRegularFile(path)) {
            response.setStatus(404);
            return;
        }
        String fileName = path.getFileName().toString();
        String ext = fileName.contains(".")
                ? fileName.substring(fileName.lastIndexOf('.') + 1).toLowerCase() : "";
        String mime = switch (ext) {
            case "jpg", "jpeg" -> "image/jpeg";
            case "png" -> "image/png";
            case "gif" -> "image/gif";
            case "webp" -> "image/webp";
            case "bmp" -> "image/bmp";
            default -> "application/octet-stream";
        };
        response.setContentType(mime);
        response.setHeader(HttpHeaders.CACHE_CONTROL, "public, max-age=86400");
        try {
            Files.copy(path, response.getOutputStream());
        } catch (Exception e) {
            log.warn("输出图片失败 {}: {}", fileName, e.getMessage());
        }
    }
}
