package com.wrt.excel.order.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 给对方出的选择题。
 */
@Data
@TableName("quiz_question")
public class QuizQuestion implements Serializable {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long familyId;

    private Long askerUserId;

    private Long answererUserId;

    private String title;

    private String optionA;

    private String optionB;

    private String optionC;

    private String optionD;

    /** A/B/C/D，揭晓前不对答题方返回。 */
    private String correctOption;

    private String answerOption;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "Asia/Shanghai")
    private LocalDateTime answeredAt;

    /** 1 答中，0 未中，未答为 null。 */
    private Integer isCorrect;

    private Integer rewardCoins;

    /** 1 已发放爱心币。 */
    private Integer rewarded;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "Asia/Shanghai")
    private LocalDateTime inviteSeenAt;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "Asia/Shanghai")
    private LocalDateTime createdAt;
}
