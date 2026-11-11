package com.wrt.excel.order.entity;

import com.baomidou.mybatisplus.annotation.*;
import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.Data;
import java.io.Serializable;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;

/**
 * 纪念日实体
 */
@Data
@TableName("anniversary")
public class Anniversary implements Serializable {
    
    @TableId(type = IdType.AUTO)
    private Long id;
    
    /**
     * 用户ID
     */
    private Long userId;

    /**
     * 家庭/情侣共同空间 ID（同家庭成员共享读写）
     */
    private Long familyId;
    
    /**
     * 纪念日名称
     */
    private String name;
    
    /**
     * 日期
     */
    private LocalDate date;
    
    /**
     * 类型：birthday/first_date/wedding/custom
     */
    private String type;
    
    /**
     * 描述
     */
    private String description;
    
    /**
     * 提前提醒天数（0=当天提醒）
     */
    private Integer reminderDays;

    /**
     * 是否开启提前提醒：1开启 0关闭
     */
    private Integer reminderEnabled;

    /**
     * 提醒时刻（几点几分，Asia/Shanghai）
     */
    @JsonFormat(pattern = "HH:mm")
    private LocalTime reminderTime;

    /**
     * 上次提醒发送时间（同日去重）
     */
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "Asia/Shanghai")
    private LocalDateTime lastReminderSentAt;
    
    /**
     * 是否启用
     */
    private Integer isActive;
    
    /**
     * 创建时间
     */
    @TableField(fill = FieldFill.INSERT)
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "Asia/Shanghai")
    private LocalDateTime createdAt;
    
    /**
     * 更新时间
     */
    @TableField(fill = FieldFill.INSERT_UPDATE)
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "Asia/Shanghai")
    private LocalDateTime updatedAt;
}
