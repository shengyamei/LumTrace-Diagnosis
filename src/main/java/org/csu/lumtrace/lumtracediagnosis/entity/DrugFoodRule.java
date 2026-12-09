package org.csu.lumtrace.lumtracediagnosis.entity;

import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 药品-饮食禁忌（对应 t_drug_food_rule，架构说明书 2.5）
 * <p>
 * 命中即直接返回，不经大模型；未命中才转大模型整理。
 */
@Data
public class DrugFoodRule implements Serializable {
    private static final long serialVersionUID = 1L;

    private Long id;
    /** 药品名 */
    private String drugName;
    /** 禁忌人群/疾病（成员D医学合规交付表） */
    private String contraindication;
    /** 禁忌食物，多个用顿号分隔 */
    private String forbidFood;
    /** 推荐饮食 */
    private String suggestFood;
    /** 原因与就医提示 */
    private String tip;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
}
