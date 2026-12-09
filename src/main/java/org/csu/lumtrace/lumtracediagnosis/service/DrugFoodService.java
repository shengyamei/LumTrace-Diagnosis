package org.csu.lumtrace.lumtracediagnosis.service;

import org.csu.lumtrace.lumtracediagnosis.dto.response.DrugFoodResponse;
import org.csu.lumtrace.lumtracediagnosis.entity.DrugFoodRule;

import java.util.List;

/**
 * 用药-饮食禁忌查询（架构说明书 2.3 模块五 / 功能四）
 */
public interface DrugFoodService {

    /**
     * 知识库优先，未命中转大模型整理；两者都不可用时返回兜底话术。
     *
     * @param drugName 药品名，支持「头孢」这类模糊输入
     */
    DrugFoodResponse query(String drugName);

    /** 当前知识库全部药品，供联调与验收核对 */
    List<DrugFoodRule> listAll();
}
