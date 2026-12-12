package com.wrt.excel.order.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDate;
import java.time.LocalDateTime;

@Data
@TableName("period_day")
public class PeriodDay implements Serializable {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long familyId;

    private LocalDate dayDate;

    private Integer inPeriod;

    /** LIGHT / MID / HEAVY */
    private String flow;

    /** 0-3 */
    private Integer pain;

    private String symptoms;

    private String note;

    private Long recordedBy;

    private Long updatedBy;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "Asia/Shanghai")
    private LocalDateTime createdAt;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "Asia/Shanghai")
    private LocalDateTime updatedAt;
}
