package com.wrt.excel.system.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.http.converter.StringHttpMessageConverter;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * 字符编码配置。
 * 使用 extendMessageConverters，避免 configureMessageConverters 清空 Boot 默认的 Jackson 转换器。
 */
@Configuration
public class EncodingConfig implements WebMvcConfigurer {

    @Override
    public void extendMessageConverters(List<HttpMessageConverter<?>> converters) {
        for (int i = 0; i < converters.size(); i++) {
            if (converters.get(i) instanceof StringHttpMessageConverter) {
                converters.set(i, new StringHttpMessageConverter(StandardCharsets.UTF_8));
                return;
            }
        }
        converters.add(0, new StringHttpMessageConverter(StandardCharsets.UTF_8));
    }
}
