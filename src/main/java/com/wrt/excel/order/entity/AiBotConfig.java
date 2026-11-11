package com.wrt.excel.order.entity;

import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 小布机器人配置项（key-value）
 */
@Data
@TableName("ai_bot_config")
public class AiBotConfig implements Serializable {

    @TableId
    private String configKey;

    private String configValue;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "Asia/Shanghai")
    private LocalDateTime updatedAt;
}
