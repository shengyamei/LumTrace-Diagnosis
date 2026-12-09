package org.csu.lumtrace.lumtracediagnosis.ai;

import org.csu.lumtrace.lumtracediagnosis.ai.llm.LlmClient;
import org.csu.lumtrace.lumtracediagnosis.ai.llm.LlmUnavailableException;
import org.csu.lumtrace.lumtracediagnosis.ai.llm.PromptTemplates;
import org.csu.lumtrace.lumtracediagnosis.common.constant.AppConstants;
import org.csu.lumtrace.lumtracediagnosis.dto.response.DrugFoodResponse;
import org.csu.lumtrace.lumtracediagnosis.filter.SensitiveWordFilter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 禁忌查询的大模型兜底（架构说明书 2.4 / 功能四）。
 * <p>
 * 只在本地禁忌库未命中时被调用；输出必须经 {@link SensitiveWordFilter} 过滤，
 * 任何异常一律抛 {@link LlmUnavailableException}，由 Service 层降级为兜底话术。
 */
@Component
public class DrugFoodAiEngine {
    private static final Logger log = LoggerFactory.getLogger(DrugFoodAiEngine.class);

    @Autowired
    private LlmClient llmClient;

    @Autowired
    private SensitiveWordFilter sensitiveWordFilter;

    public DrugFoodResponse query(String drugName) {
        if (!llmClient.isAvailable()) {
            throw new LlmUnavailableException(
                    llmClient.isOffline() ? "离线模式已开启" : "大模型 apiKey 未配置");
        }

        String content = llmClient.chat(
                PromptTemplates.DRUG_FOOD_SYSTEM_PROMPT,
                PromptTemplates.buildDrugFoodPrompt(drugName));

        String forbidFood = extractField(content, "forbidFood");
        String suggestFood = extractField(content, "suggestFood");
        String tip = extractField(content, "tip");
        String contraindication = extractField(content, "contraindication");
        if (forbidFood == null && suggestFood == null && tip == null) {
            throw new LlmUnavailableException("大模型返回无法解析为禁忌结构: " + content);
        }

        boolean filtered = false;
        SensitiveWordFilter.FilterResult forbidResult = sensitiveWordFilter.check(forbidFood);
        forbidFood = forbidResult.safeText();
        filtered = filtered || forbidResult.blocked() || !forbidResult.hitWords().isEmpty();

        SensitiveWordFilter.FilterResult suggestResult = sensitiveWordFilter.check(suggestFood);
        suggestFood = suggestResult.safeText();
        filtered = filtered || suggestResult.blocked() || !suggestResult.hitWords().isEmpty();

        SensitiveWordFilter.FilterResult tipResult = sensitiveWordFilter.check(tip);
        tip = tipResult.safeText();
        filtered = filtered || tipResult.blocked() || !tipResult.hitWords().isEmpty();

        SensitiveWordFilter.FilterResult contraResult = sensitiveWordFilter.check(contraindication);
        contraindication = contraResult.safeText();
        filtered = filtered || contraResult.blocked() || !contraResult.hitWords().isEmpty();

        log.info("大模型禁忌整理结果: drug={}, forbid={}, filtered={}", drugName, forbidFood, filtered);

        DrugFoodResponse resp = new DrugFoodResponse();
        resp.setQueryName(drugName);
        resp.setDrugName(drugName);
        resp.setContraindication(contraindication);
        resp.setForbidFood(forbidFood);
        resp.setSuggestFood(suggestFood);
        resp.setTip(tip);
        resp.setSource(AppConstants.SOURCE_AI);
        resp.setMatched(false);
        resp.setAiFiltered(filtered);
        resp.setNotice(AppConstants.AI_GENERATED_NOTICE);
        resp.setDisclaimer(AppConstants.DISCLAIMER_DRUG);
        resp.setOfflineMode(llmClient.isOffline());
        return resp;
    }

    /** 从模型输出中抽取 JSON 字段；容忍代码块包裹与多余解释文字 */
    private static String extractField(String text, String field) {
        if (text == null || text.isBlank()) return null;
        Pattern p = Pattern.compile("\"" + Pattern.quote(field) + "\"\\s*:\\s*\"([^\"]*)\"");
        Matcher m = p.matcher(text);
        return m.find() ? m.group(1) : null;
    }

    /** 供测试与调试使用：当前是否可调用大模型 */
    public boolean isAvailable() {
        return llmClient.isAvailable();
    }
}
