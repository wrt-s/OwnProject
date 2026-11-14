package com.wrt.excel.order.entity;

import com.baomidou.mybatisplus.annotation.*;
import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 许愿菜
 */
@Data
@TableName("wish_dish")
public class WishDish implements Serializable {

    public static final String STATUS_PENDING = "PENDING";
    public static final String STATUS_ACCEPTED = "ACCEPTED";
    public static final String STATUS_COMPLETED = "COMPLETED";
    public static final String STATUS_CANCELLED = "CANCELLED";
    public static final String STATUS_REJECTED = "REJECTED";

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long familyId;

    /** 许愿人 */
    private Long userId;

    /** 菜单菜品 ID，自定义许愿时为空 */
    private Long dishId;

    private String dishName;

    private String remark;

    /** PENDING / ACCEPTED / COMPLETED / CANCELLED / REJECTED */
    private String status;

    private Long acceptedBy;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "Asia/Shanghai")
    private LocalDateTime acceptedAt;

    /** 接单时自动生成的订单（仅菜单菜） */
    private Long orderId;

    /** 拒绝/关闭原因 */
    private String closeReason;

    @TableField(fill = FieldFill.INSERT)
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "Asia/Shanghai")
    private LocalDateTime createdAt;

    @TableField(fill = FieldFill.INSERT_UPDATE)
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "Asia/Shanghai")
    private LocalDateTime updatedAt;

    @TableField(exist = false)
    private String userNickname;

    @TableField(exist = false)
    private String acceptedByNickname;

    @TableField(exist = false)
    private String statusLabel;
}
