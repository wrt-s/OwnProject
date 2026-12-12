package com.wrt.excel.order.dto;

import lombok.Data;

/**
 * 注册请求：创建家庭 或 凭邀请码加入家庭。
 */
@Data
public class RegisterRequest {
    /** 手机号（登录账号，11 位） */
    private String phone;
    /** 明文密码，服务端 MD5 存储 */
    private String password;
    /** 昵称 */
    private String nickname;
    /** 模式：CREATE=创建家庭，JOIN=加入家庭 */
    private String mode;
    /** 加入家庭时的邀请码 */
    private String inviteCode;
    /** 创建家庭时的家庭名称（可选） */
    private String familyName;
    /** 记住登录 */
    private Boolean rememberMe;
}
