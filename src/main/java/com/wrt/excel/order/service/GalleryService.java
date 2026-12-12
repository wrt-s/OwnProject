package com.wrt.excel.order.service;

import com.wrt.excel.order.dto.GalleryImageDTO;
import jakarta.annotation.PostConstruct;
import lombok.Data;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

/**
 * 一二布布图库：扫描本地目录，缓存文件索引，提供分页列表与按 id 取图。
 * 图片 id 为「规范化路径」的 MD5，URL 中不暴露中文/空格，且天然防目录穿越。
 */
@Slf4j
@Service
public class GalleryService {

    @Value("${love.gallery.dir:D:/me/onetwo/photo}")
    private String galleryDir;

    /** 扫描缓存：id -> 真实路径 */
    private volatile List<GalleryEntry> cache = Collections.emptyList();
    private volatile Path rootPath;

    private static final List<String> IMAGE_EXT = List.of("jpg", "jpeg", "png", "gif", "webp", "bmp");

    @PostConstruct
    public void init() {
        refresh();
    }

    /** 重新扫描目录，返回图片数量 */
    public synchronized int refresh() {
        Path root;
        try {
            root = Paths.get(galleryDir).toAbsolutePath().normalize();
        } catch (Exception e) {
            log.warn("图库目录配置无效: {}", galleryDir);
            this.rootPath = null;
            this.cache = Collections.emptyList();
            return 0;
        }
        if (!Files.isDirectory(root)) {
            log.warn("图库目录不存在或不是文件夹: {}", root);
            this.rootPath = root;
            this.cache = Collections.emptyList();
            return 0;
        }
        List<GalleryEntry> entries = new ArrayList<>();
        try (Stream<Path> stream = Files.walk(root, 1)) {
            stream.filter(Files::isRegularFile)
                    .filter(p -> {
                        String ext = extOf(p.getFileName().toString());
                        return IMAGE_EXT.contains(ext);
                    })
                    .sorted(Comparator.comparing(p -> p.getFileName().toString()))
                    .forEach(p -> {
                        try {
                            entries.add(buildEntry(p));
                        } catch (Exception e) {
                            log.warn("跳过图片 {}: {}", p, e.getMessage());
                        }
                    });
        } catch (IOException e) {
            log.error("扫描图库目录失败: {}", root, e);
        }
        this.rootPath = root;
        this.cache = entries;
        log.info("图库已加载 {} 张图片，目录={}", entries.size(), root);
        return entries.size();
    }

    private GalleryEntry buildEntry(Path path) throws Exception {
        String fileName = path.getFileName().toString();
        String abs = path.toAbsolutePath().normalize().toString();
        String id = md5(abs);
        String ext = extOf(fileName);

        GalleryImageDTO dto = new GalleryImageDTO();
        dto.setId(id);
        dto.setFileName(fileName);
        dto.setExt(ext);
        dto.setMimeType(mimeOf(ext));
        dto.setAnimated("gif".equals(ext) || "webp".equals(ext));
        try {
            dto.setSizeBytes(Files.size(path));
        } catch (IOException ignore) {
        }
        parseNameAndSize(fileName, dto);
        return new GalleryEntry(id, path, dto);
    }

    /** 从文件名解析友好名与尺寸：0001_300x310_hash_来源.jpg -> 名称=来源, 300x310 */
    private void parseNameAndSize(String fileName, GalleryImageDTO dto) {
        String base = fileName.substring(0, fileName.length() - dto.getExt().length() - 1);
        String[] parts = base.split("_", -1);
        String friendly = base;
        if (parts.length >= 3) {
            // 取最后一个非空片段作为展示名（通常是来源/标题）
            for (int i = parts.length - 1; i >= 0; i--) {
                if (!parts[i].isBlank()) {
                    friendly = parts[i].trim();
                    break;
                }
            }
            // 解析第一个 WxH 片段
            for (String part : parts) {
                java.util.regex.Matcher m = java.util.regex.Pattern
                        .compile("^(\\d{2,5})[xX](\\d{2,5})$").matcher(part);
                if (m.matches()) {
                    try {
                        dto.setWidth(Integer.parseInt(m.group(1)));
                        dto.setHeight(Integer.parseInt(m.group(2)));
                    } catch (NumberFormatException ignore) {
                    }
                    break;
                }
            }
        }
        if (friendly.isBlank()) friendly = base;
        dto.setName(friendly);
    }

    /** 分页列表 */
    public PageResult list(int page, int size) {
        if (page < 1) page = 1;
        if (size < 1) size = 24;
        if (size > 60) size = 60;
        List<GalleryEntry> all = cache;
        int total = all.size();
        int pages = total == 0 ? 0 : (int) Math.ceil((double) total / size);
        int from = Math.min((page - 1) * size, total);
        int to = Math.min(from + size, total);
        List<GalleryImageDTO> items = new ArrayList<>();
        for (int i = from; i < to; i++) {
            items.add(all.get(i).getDto());
        }
        return new PageResult(page, size, total, pages, items);
    }

    /** 按 id 找真实路径；找不到返回 null（id 来自白名单缓存，天然防穿越） */
    public Path resolve(String id) {
        if (id == null || id.isBlank()) return null;
        for (GalleryEntry e : cache) {
            if (e.getId().equals(id)) return e.getPath();
        }
        return null;
    }

    public int count() {
        return cache.size();
    }

    public Path rootPath() {
        return rootPath;
    }

    private static String extOf(String fileName) {
        int idx = fileName.lastIndexOf('.');
        if (idx < 0 || idx == fileName.length() - 1) return "";
        return fileName.substring(idx + 1).toLowerCase(Locale.ROOT);
    }

    private static String mimeOf(String ext) {
        return switch (ext) {
            case "jpg", "jpeg" -> "image/jpeg";
            case "png" -> "image/png";
            case "gif" -> "image/gif";
            case "webp" -> "image/webp";
            case "bmp" -> "image/bmp";
            default -> "application/octet-stream";
        };
    }

    private static String md5(String s) throws Exception {
        MessageDigest md = MessageDigest.getInstance("MD5");
        byte[] bytes = md.digest(s.getBytes(StandardCharsets.UTF_8));
        StringBuilder sb = new StringBuilder(32);
        for (byte b : bytes) sb.append(String.format("%02x", b & 0xff));
        return sb.toString();
    }

    @Data
    public static class PageResult {
        private final int page;
        private final int size;
        private final int total;
        private final int pages;
        private final List<GalleryImageDTO> list;

        public PageResult(int page, int size, int total, int pages, List<GalleryImageDTO> list) {
            this.page = page;
            this.size = size;
            this.total = total;
            this.pages = pages;
            this.list = list;
        }
    }

    @Data
    private static class GalleryEntry {
        private final String id;
        private final Path path;
        private final GalleryImageDTO dto;

        GalleryEntry(String id, Path path, GalleryImageDTO dto) {
            this.id = id;
            this.path = path;
            this.dto = dto;
        }
    }
}
