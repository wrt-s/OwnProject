package com.wrt.excel.order.dto;

import lombok.Data;

/**
 * 图库单张图片信息（不含二进制）。
 */
@Data
public class GalleryImageDTO {
    /** 图片访问 id（文件名的安全 hash，用于 /api/gallery/image?id=） */
    private String id;
    /** 友好展示名（去掉序号/尺寸/来源后缀） */
    private String name;
    /** 原始文件名 */
    private String fileName;
    /** 扩展名（小写，如 jpg/gif/webp） */
    private String ext;
    /** MIME 类型 */
    private String mimeType;
    /** 文件大小（字节） */
    private long sizeBytes;
    /** 图片宽度（-1 表示未知） */
    private int width = -1;
    /** 图片高度（-1 表示未知） */
    private int height = -1;
    /** 是否为动图 */
    private boolean animated;
}
