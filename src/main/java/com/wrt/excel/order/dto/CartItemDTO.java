package com.wrt.excel.order.dto;

import lombok.Data;
import java.util.List;

/**
 * 购物车项DTO
 */
@Data
public class CartItemDTO {
    
    /**
     * 菜品ID
     */
    private Long dishId;
    
    /**
     * 数量
     */
    private Integer quantity;
    
    /**
     * 备注
     */
    private String remark;

    /**
     * 盲盒 8 折优惠记录 ID（仅优惠那一份携带；服务端核验后才计价）
     */
    private Long blindBoxRecordId;
}
