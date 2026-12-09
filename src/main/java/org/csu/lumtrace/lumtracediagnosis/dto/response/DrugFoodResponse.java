package org.csu.lumtrace.lumtracediagnosis.dto.response;

import lombok.Data;

import java.io.Serializable;

/**
 * 用药-饮食禁忌查询结果。
 * <p>
 * source 取值见 {@code AppConstants.SOURCE_KB / SOURCE_AI / SOURCE_NONE}，
 * 前端据此展示「知识库」或「AI整理，仅供参考」标识（架构说明书 4.5 功能四）。
 */
@Data
public class DrugFoodResponse implements Serializable {
    private static final long serialVersionUID = 1L;

    /** 用户输入的药名 */
    private String queryName;
    /** 知识库命中的标准药名；AI 整理或未命中时同 queryName */
    private String drugName;
    /** 禁忌人群/疾病（成员D医学合规交付表） */
    private String contraindication;
    private String forbidFood;
    private String suggestFood;
    private String tip;
    /** KB / AI / NONE */
    private String source;
    /** 是否命中本地知识库 */
    private Boolean matched;
    /** AI 输出是否触发过敏感词过滤 */
    private Boolean aiFiltered;
    /** AI 整理提示语，知识库命中时为空 */
    private String notice;
    /** 固定免责声明 */
    private String disclaimer;
    /** 当前是否处于离线降级模式，客户端据此置灰「AI 整理」标识 */
    private Boolean offlineMode;
}
