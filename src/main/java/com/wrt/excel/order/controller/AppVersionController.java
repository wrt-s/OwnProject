package com.wrt.excel.order.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.core.io.ResourceLoader;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 免登录 App 版本检查。优先读外部 uploads/apk/version.json，其次 classpath，最后 yml 默认值。
 */
@Slf4j
@RestController
@RequestMapping("/api/app")
@RequiredArgsConstructor
public class AppVersionController {

    private final ObjectMapper objectMapper;
    private final ResourceLoader resourceLoader;

    @Value("${love.upload.dir:uploads}")
    private String uploadDir;

    @Value("${love.app.version-code:12}")
    private int defaultVersionCode;

    @Value("${love.app.version-name:1.1.1-bubu}")
    private String defaultVersionName;

    @Value("${love.app.apk-url:http://47.102.84.75/uploads/apk/Love-1.1.1-bubu.apk}")
    private String defaultApkUrl;

    @Value("${love.app.force-update:false}")
    private boolean defaultForceUpdate;

    @Value("${love.app.changelog:布布大厨 1.1.0：换新图标与应用名，支持应用内检查更新。}")
    private String defaultChangelog;

    @GetMapping("/version")
    public Map<String, Object> version() {
        Map<String, Object> data = loadVersionData();
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("code", 200);
        result.put("message", "ok");
        result.put("data", data);
        // Also flatten for clients that read top-level fields
        result.putAll(data);
        return result;
    }

    private Map<String, Object> loadVersionData() {
        Map<String, Object> fromFile = tryReadFile(Paths.get(uploadDir, "apk", "version.json").toAbsolutePath().normalize());
        if (fromFile != null) return fromFile;

        Map<String, Object> fromCp = tryReadClasspath("classpath:apk/version.json");
        if (fromCp != null) return fromCp;

        return defaults();
    }

    private Map<String, Object> tryReadFile(Path path) {
        try {
            if (!Files.isRegularFile(path)) return null;
            try (InputStream in = Files.newInputStream(path)) {
                return normalize(objectMapper.readValue(in, Map.class));
            }
        } catch (Exception e) {
            log.warn("read version.json failed: {} -> {}", path, e.getMessage());
            return null;
        }
    }

    private Map<String, Object> tryReadClasspath(String location) {
        try {
            Resource res = resourceLoader.getResource(location);
            if (!res.exists()) return null;
            try (InputStream in = res.getInputStream()) {
                return normalize(objectMapper.readValue(in, Map.class));
            }
        } catch (Exception e) {
            log.debug("classpath version.json missing: {}", e.getMessage());
            return null;
        }
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> normalize(Map<?, ?> raw) {
        Map<String, Object> out = defaults();
        if (raw == null) return out;
        Object nested = raw.get("data");
        Map<?, ?> src = raw;
        if (nested instanceof Map<?, ?> m) {
            src = m;
        }
        copyIfPresent(src, out, "versionCode");
        copyIfPresent(src, out, "versionName");
        copyIfPresent(src, out, "apkUrl");
        copyIfPresent(src, out, "forceUpdate");
        copyIfPresent(src, out, "changelog");
        copyIfPresent(src, out, "sha256");
        return out;
    }

    private void copyIfPresent(Map<?, ?> src, Map<String, Object> out, String key) {
        if (src.containsKey(key) && src.get(key) != null) {
            out.put(key, src.get(key));
        }
    }

    private Map<String, Object> defaults() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("versionCode", defaultVersionCode);
        m.put("versionName", defaultVersionName);
        m.put("apkUrl", defaultApkUrl);
        m.put("forceUpdate", defaultForceUpdate);
        m.put("changelog", defaultChangelog);
        return m;
    }
}
