package org.csu.lumtrace.lumtracediagnosis.ai;

import org.csu.lumtrace.lumtracediagnosis.ai.llm.LlmClient;
import org.csu.lumtrace.lumtracediagnosis.ai.llm.LlmUnavailableException;
import org.csu.lumtrace.lumtracediagnosis.common.constant.AppConstants;
import org.csu.lumtrace.lumtracediagnosis.dto.response.DrugFoodResponse;
import org.csu.lumtrace.lumtracediagnosis.filter.SensitiveWordFilter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.DefaultResourceLoader;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 禁忌查询大模型兜底的合规测试：AI 输出必须经过敏感词过滤。
 */
class DrugFoodAiEngineTest {

    private LlmClient llmClient;
    private DrugFoodAiEngine engine;

    @BeforeEach
    void setUp() {
        llmClient = mock(LlmClient.class);
        SensitiveWordFilter filter = new SensitiveWordFilter(new DefaultResourceLoader());
        filter.init();

        engine = new DrugFoodAiEngine();
        ReflectionTestUtils.setField(engine, "llmClient", llmClient);
        ReflectionTestUtils.setField(engine, "sensitiveWordFilter", filter);
    }

    @Test
    @DisplayName("D8：正常的「服用期间」文案只软化，不整句丢弃")
    void shouldSoftenNormalMedicationWording() {
        when(llmClient.isAvailable()).thenReturn(true);
        when(llmClient.chat(anyString(), anyString())).thenReturn(
                "{\"forbidFood\":\"服用头孢期间禁止饮酒\",\"suggestFood\":\"清淡饮食\",\"tip\":\"酒精可能影响药效\"}");

        DrugFoodResponse resp = engine.query("头孢");

        assertEquals(AppConstants.SOURCE_AI, resp.getSource());
        assertTrue(resp.getAiFiltered(), "触发过滤时 aiFiltered 应为 true");
        assertEquals("使用头孢期间禁止饮酒", resp.getForbidFood());
        assertEquals(AppConstants.AI_GENERATED_NOTICE, resp.getNotice());
        assertEquals(AppConstants.DISCLAIMER_DRUG, resp.getDisclaimer());
    }

    @Test
    @DisplayName("模型给出具体用药建议时仍被拦截并替换为安全话术")
    void shouldFilterMedicationAdvice() {
        when(llmClient.isAvailable()).thenReturn(true);
        when(llmClient.chat(anyString(), anyString())).thenReturn(
                "{\"forbidFood\":\"建议服用头孢克肟，一次两片\",\"suggestFood\":\"清淡饮食\",\"tip\":\"用药期间避免饮酒\"}");

        DrugFoodResponse resp = engine.query("头孢");

        assertEquals(AppConstants.SAFE_SUGGESTION, resp.getForbidFood());
        assertTrue(resp.getAiFiltered());
    }

    @Test
    @DisplayName("合规输出原样返回且不标记过滤")
    void shouldKeepCompliantAiContent() {
        when(llmClient.isAvailable()).thenReturn(true);
        when(llmClient.chat(anyString(), anyString())).thenReturn(
                "{\"forbidFood\":\"酒精及含酒精饮品\",\"suggestFood\":\"清淡饮食，多饮水\",\"tip\":\"用药期间避免饮酒\"}");

        DrugFoodResponse resp = engine.query("头孢");

        assertEquals("酒精及含酒精饮品", resp.getForbidFood());
        assertEquals(Boolean.FALSE, resp.getAiFiltered());
    }

    @Test
    @DisplayName("未配置 Key 时抛 LlmUnavailableException，由 Service 降级")
    void shouldThrowWhenLlmUnavailable() {
        when(llmClient.isAvailable()).thenReturn(false);
        when(llmClient.isOffline()).thenReturn(false);

        assertThrows(LlmUnavailableException.class, () -> engine.query("头孢"));
    }

    @Test
    @DisplayName("返回内容无法解析为禁忌结构时抛异常")
    void shouldThrowWhenUnparseable() {
        when(llmClient.isAvailable()).thenReturn(true);
        when(llmClient.chat(anyString(), anyString())).thenReturn("暂时无法提供该药品信息");

        assertThrows(LlmUnavailableException.class, () -> engine.query("头孢"));
    }
}
