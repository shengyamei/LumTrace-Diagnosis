package org.csu.lumtrace.lumtracediagnosis.service;

import org.csu.lumtrace.lumtracediagnosis.ai.DrugFoodAiEngine;
import org.csu.lumtrace.lumtracediagnosis.ai.llm.LlmUnavailableException;
import org.csu.lumtrace.lumtracediagnosis.common.constant.AppConstants;
import org.csu.lumtrace.lumtracediagnosis.common.exception.BusinessException;
import org.csu.lumtrace.lumtracediagnosis.config.AiConfig;
import org.csu.lumtrace.lumtracediagnosis.dto.response.DrugFoodResponse;
import org.csu.lumtrace.lumtracediagnosis.entity.DrugFoodRule;
import org.csu.lumtrace.lumtracediagnosis.mapper.DrugFoodRuleMapper;
import org.csu.lumtrace.lumtracediagnosis.service.impl.DrugFoodServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * 禁忌查询链路：知识库优先 → 大模型兜底 → 兜底话术（功能四）。
 * <p>
 * 不依赖数据库与大模型，直接 mock Mapper 与 AI 引擎，覆盖四条主路径。
 */
class DrugFoodServiceImplTest {

    private DrugFoodRuleMapper ruleMapper;
    private DrugFoodAiEngine aiEngine;
    private AiConfig aiConfig;
    private DrugFoodServiceImpl service;

    @BeforeEach
    void setUp() {
        ruleMapper = mock(DrugFoodRuleMapper.class);
        aiEngine = mock(DrugFoodAiEngine.class);
        aiConfig = new AiConfig();

        service = new DrugFoodServiceImpl();
        ReflectionTestUtils.setField(service, "ruleMapper", ruleMapper);
        ReflectionTestUtils.setField(service, "aiEngine", aiEngine);
        ReflectionTestUtils.setField(service, "aiConfig", aiConfig);
    }

    @Test
    @DisplayName("草稿数据场景：输入「头孢」模糊命中知识库，不调用大模型")
    void shouldHitKnowledgeBase() {
        DrugFoodRule rule = new DrugFoodRule();
        rule.setDrugName("头孢克肟");
        rule.setContraindication("头孢过敏");
        rule.setForbidFood("酒精及含酒精饮品");
        rule.setSuggestFood("清淡易消化饮食，多饮水");
        rule.setTip("用药期间及停药后一周内避免饮酒");
        when(ruleMapper.selectBestMatch("头孢")).thenReturn(rule);

        DrugFoodResponse resp = service.query("头孢");

        assertEquals(AppConstants.SOURCE_KB, resp.getSource());
        assertTrue(resp.getMatched());
        assertEquals("头孢克肟", resp.getDrugName());
        assertEquals("头孢过敏", resp.getContraindication());
        assertEquals(AppConstants.DISCLAIMER_DRUG, resp.getDisclaimer());
        verifyNoInteractions(aiEngine);
    }

    @Test
    @DisplayName("未命中且大模型可用时返回 AI 整理结果并标注来源")
    void shouldFallbackToAi() {
        when(ruleMapper.selectBestMatch("某种新药")).thenReturn(null);
        DrugFoodResponse aiResult = new DrugFoodResponse();
        aiResult.setSource(AppConstants.SOURCE_AI);
        aiResult.setNotice(AppConstants.AI_GENERATED_NOTICE);
        when(aiEngine.query("某种新药")).thenReturn(aiResult);

        DrugFoodResponse resp = service.query("某种新药");

        assertEquals(AppConstants.SOURCE_AI, resp.getSource());
        assertEquals(AppConstants.AI_GENERATED_NOTICE, resp.getNotice());
    }

    @Test
    @DisplayName("离线模式下未命中直接返回提示，不调用大模型")
    void shouldReturnOfflineFallback() {
        aiConfig.setOfflineMode(true);
        when(ruleMapper.selectBestMatch("某种新药")).thenReturn(null);

        DrugFoodResponse resp = service.query("某种新药");

        assertEquals(AppConstants.SOURCE_NONE, resp.getSource());
        assertTrue(resp.getTip().contains("离线"));
        verifyNoInteractions(aiEngine);
    }

    @Test
    @DisplayName("大模型异常时降级为统一兜底话术")
    void shouldFallbackWhenAiFails() {
        when(ruleMapper.selectBestMatch("某种新药")).thenReturn(null);
        when(aiEngine.query("某种新药")).thenThrow(new LlmUnavailableException("调用超时"));

        DrugFoodResponse resp = service.query("某种新药");

        assertEquals(AppConstants.SOURCE_NONE, resp.getSource());
        assertEquals(AppConstants.DRUG_FOOD_FALLBACK, resp.getTip());
    }

    @Test
    @DisplayName("空药名返回参数错误")
    void shouldRejectBlankName() {
        assertThrows(BusinessException.class, () -> service.query("   "));
        assertThrows(BusinessException.class, () -> service.query(null));
    }
}
