package com.wrt.excel.order.entity;

import com.baomidou.mybatisplus.annotation.*;
import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.Data;
import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 盲盒抽取记录
 */
@Data
@TableName("blind_box_record")
public class BlindBoxRecord implements Serializable {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long userId;

    private Long dishId;

    /** 菜品名称（冗余） */
    private String dishName;

    /** 菜品价格（冗余，与 originalPrice 同义） */
    private Integer dishPrice;

    /** 抽中时原价（按该币种数量，不跨类型折算） */
    private Integer originalPrice;

    /** 8 折后价格：原价为 0 仍为 0，否则 max(1, floor(原价 * 0.8)) */
    private Integer discountPrice;

    /** 价格类型：爱心币 / 亲亲 / 抱抱 */
    private String priceType;

    /** 优惠截止时间（抽取后 24 小时，Asia/Shanghai） */
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "Asia/Shanghai")
    private LocalDateTime expiresAt;

    /** 核销订单 ID，非空表示已使用 */
    private Long usedOrderId;

    /** 本次消耗爱心币（已改为免费开启，新记录恒为 0；历史扣币记录保留） */
    private Integer costCoins;

    @TableField(fill = FieldFill.INSERT)
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "Asia/Shanghai")
    private LocalDateTime createdAt;
}
