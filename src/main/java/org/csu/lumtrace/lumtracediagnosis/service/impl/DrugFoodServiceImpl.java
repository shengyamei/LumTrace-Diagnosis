package org.csu.lumtrace.lumtracediagnosis.service.impl;

import org.csu.lumtrace.lumtracediagnosis.ai.DrugFoodAiEngine;
import org.csu.lumtrace.lumtracediagnosis.common.constant.AppConstants;
import org.csu.lumtrace.lumtracediagnosis.common.exception.BusinessException;
import org.csu.lumtrace.lumtracediagnosis.config.AiConfig;
import org.csu.lumtrace.lumtracediagnosis.dto.response.DrugFoodResponse;
import org.csu.lumtrace.lumtracediagnosis.entity.DrugFoodRule;
import org.csu.lumtrace.lumtracediagnosis.mapper.DrugFoodRuleMapper;
import org.csu.lumtrace.lumtracediagnosis.service.DrugFoodService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * 禁忌查询：本地知识库优先（秒级返回），未命中再调大模型整理，
 * 并统一标注来源与免责声明（架构说明书 2.4 / 4.5 功能四）。
 */
@Service
public class DrugFoodServiceImpl implements DrugFoodService {
    private static final Logger log = LoggerFactory.getLogger(DrugFoodServiceImpl.class);

    @Autowired
    private DrugFoodRuleMapper ruleMapper;

    @Autowired
    private DrugFoodAiEngine aiEngine;

    @Autowired
    private AiConfig aiConfig;

    @Override
    public DrugFoodResponse query(String drugName) {
        if (drugName == null || drugName.isBlank()) {
            throw new BusinessException(400, "请输入药品名称");
        }
        String name = drugName.trim();

        DrugFoodRule rule = ruleMapper.selectBestMatch(name);
        if (rule != null) {
            log.info("禁忌库命中: query={}, drug={}", name, rule.getDrugName());
            return fromKnowledgeBase(name, rule);
        }

        // 离线模式：不调用大模型，明确告知未收录
        if (Boolean.TRUE.equals(aiConfig.getOfflineMode())) {
            log.info("禁忌库未命中且处于离线模式: {}", name);
            return fallback(name, "离线模式已开启，知识库暂未收录该药品，建议咨询药师。");
        }

        try {
            DrugFoodResponse aiResult = aiEngine.query(name);
            log.info("禁忌查询转大模型整理: query={}", name);
            return aiResult;
        } catch (Exception e) {
            log.warn("禁忌查询大模型兜底失败: query={}, reason={}", name, e.getMessage());
            return fallback(name, AppConstants.DRUG_FOOD_FALLBACK);
        }
    }

    @Override
    public List<DrugFoodRule> listAll() {
        return ruleMapper.selectAll();
    }

    private DrugFoodResponse fromKnowledgeBase(String queryName, DrugFoodRule rule) {
        DrugFoodResponse resp = new DrugFoodResponse();
        resp.setQueryName(queryName);
        resp.setDrugName(rule.getDrugName());
        resp.setContraindication(rule.getContraindication());
        resp.setForbidFood(rule.getForbidFood());
        resp.setSuggestFood(rule.getSuggestFood());
        resp.setTip(rule.getTip());
        resp.setSource(AppConstants.SOURCE_KB);
        resp.setMatched(true);
        resp.setAiFiltered(false);
        resp.setOfflineMode(Boolean.TRUE.equals(aiConfig.getOfflineMode()));
        resp.setDisclaimer(AppConstants.DISCLAIMER_DRUG);
        return resp;
    }

    private DrugFoodResponse fallback(String queryName, String message) {
        DrugFoodResponse resp = new DrugFoodResponse();
        resp.setQueryName(queryName);
        resp.setDrugName(queryName);
        resp.setTip(message);
        resp.setSource(AppConstants.SOURCE_NONE);
        resp.setMatched(false);
        resp.setAiFiltered(false);
        resp.setOfflineMode(Boolean.TRUE.equals(aiConfig.getOfflineMode()));
        resp.setDisclaimer(AppConstants.DISCLAIMER_DRUG);
        return resp;
    }
}
