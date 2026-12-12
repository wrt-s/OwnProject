package com.wrt.excel.order.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 布布解梦记录
 */
@Data
@TableName("dream_interpret")
public class DreamInterpret implements Serializable {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long userId;

    private Long familyId;

    private LocalDate dreamDate;

    private String dreamText;

    private String tags;

    private String mood;

    private String moodLabel;

    private String interpretText;

    private String tipText;

    private Long dishId;

    private String dishName;

    /** RULE / AI */
    private String engine;

    /** 1 = 附了运势同日彩蛋 */
    private Integer fortuneEgg;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "Asia/Shanghai")
    private LocalDateTime sharedAt;

    private Long sharedToUserId;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "Asia/Shanghai")
    private LocalDateTime partnerSeenAt;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "Asia/Shanghai")
    private LocalDateTime createdAt;
}
