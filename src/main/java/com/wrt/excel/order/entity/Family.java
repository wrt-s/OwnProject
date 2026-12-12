package com.wrt.excel.order.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 家庭（情侣共同空间）元信息。
 * 成员归属以 user.family_id 为准，本表只存名称 / 邀请码 / 创建人。
 */
@Data
@TableName("family")
public class Family implements Serializable {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 家庭名称 */
    private String name;

    /** 邀请码（唯一） */
    private String inviteCode;

    /** 创建者用户ID */
    private Long ownerId;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "Asia/Shanghai")
    private LocalDateTime createdAt;
}
