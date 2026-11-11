package com.wrt.excel.order.entity;

import com.baomidou.mybatisplus.annotation.*;
import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.Data;
import java.io.Serializable;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;

/**
 * 家庭待办事项实体
 */
@Data
@TableName("todo_item")
public class TodoItem implements Serializable {
    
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
     * 标题
     */
    private String title;
    
    /**
     * 详细描述
     */
    private String description;
    
    /**
     * 优先级：high/medium/low
     */
    private String priority;
    
    /**
     * 状态：pending/in_progress/completed
     */
    private String status;
    
    /**
     * 负责人：布布/佳宝/一起
     */
    private String assignee;
    
    /**
     * 截止日期
     */
    private LocalDate dueDate;

    /**
     * 提前提醒天数（0=截止当天提醒）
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
     * 旧提醒状态：pending/sent/cancelled（兼容保留，调度不再依赖）
     */
    private String reminderStatus;
    
    /**
     * 完成时间
     */
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "Asia/Shanghai")
    private LocalDateTime completedAt;
    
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
