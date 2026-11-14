package com.wrt.excel.order.entity;

import com.baomidou.mybatisplus.annotation.*;
import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 家人位置足迹 - 按时间追加的轨迹点
 */
@Data
@TableName("family_member_location_trail")
public class FamilyMemberLocationTrail implements Serializable {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long familyId;

    private Long userId;

    /** 上报时昵称快照 */
    private String nickname;

    /** 上报时角色 ORDERER / CHEF */
    private String role;

    private Double lat;

    private Double lng;

    /** 精度（米） */
    private Double accuracy;

    /** 位置名称 / POI */
    private String placeName;

    /** 街道 / 门牌 */
    private String street;

    /** 完整地址 */
    private String address;

    /** 足迹时间（Asia/Shanghai） */
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "Asia/Shanghai")
    private LocalDateTime recordedAt;

    @TableField(fill = FieldFill.INSERT)
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "Asia/Shanghai")
    private LocalDateTime createdAt;

    @TableField(fill = FieldFill.INSERT_UPDATE)
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "Asia/Shanghai")
    private LocalDateTime updatedAt;
}
