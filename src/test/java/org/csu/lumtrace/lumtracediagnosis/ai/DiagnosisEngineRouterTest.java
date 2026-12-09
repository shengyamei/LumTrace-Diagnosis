package org.csu.lumtrace.lumtracediagnosis.ai;

import org.csu.lumtrace.lumtracediagnosis.ai.llm.LlmClient;
import org.csu.lumtrace.lumtracediagnosis.ai.llm.LlmUnavailableException;
import org.csu.lumtrace.lumtracediagnosis.common.constant.AppConstants;
import org.csu.lumtrace.lumtracediagnosis.dto.request.DiagnosisRequest;
import org.csu.lumtrace.lumtracediagnosis.dto.response.DiagnosisResponse;
import org.csu.lumtrace.lumtracediagnosis.mapper.SymptomMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * 大模型兜底器测试（架构说明书 2.4：规则库优先，大模型仅兜底）。
 * <p>
 * 覆盖四条路径：离线不调用、在线正常兜底、模型异常转标准话术、引擎标识展示。
 */
class DiagnosisEngineRouterTest {

    private DiagnosisEngineRouter router;
    private LlmDiagnosisEngine llmEngine;
    private LlmClient llmClient;

    @BeforeEach
    void setUp() {
        llmEngine = mock(LlmDiagnosisEngine.class);
        llmClient = mock(LlmClient.class);

        router = new DiagnosisEngineRouter();
        ReflectionTestUtils.setField(router, "llmEngine", llmEngine);
        ReflectionTestUtils.setField(router, "llmClient", llmClient);
        ReflectionTestUtils.setField(router, "symptomMapper", mock(SymptomMapper.class));
    }

    @Test
    @DisplayName("离线模式：不发外部请求，返回 NONE 兜底建议")
    void shouldNotCallLlmWhenOffline() {
        when(llmClient.isOffline()).thenReturn(true);

        DiagnosisResponse resp = router.diagnose(new DiagnosisRequest(), Map.of());

        assertEquals(AppConstants.ENGINE_NONE, resp.getEngine());
        assertEquals(AppConstants.TRIAGE_FALLBACK_SUGGESTION, resp.getSuggestion());
        assertNull(resp.getDeptName());
        assertTrue(resp.getCandidates().isEmpty());
        assertEquals(AppConstants.DISCLAIMER_AI, resp.getDisclaimer());
        verifyNoInteractions(llmEngine);
    }

    @Test
    @DisplayName("在线且模型可用：返回大模型兜底结果")
    void shouldUseLlmWhenAvailable() {
        when(llmClient.isOffline()).thenReturn(false);
        DiagnosisResponse llmResp = new DiagnosisResponse();
        llmResp.setDeptName("耳鼻喉科");
        llmResp.setTip("多饮水");
        llmResp.setEngine(AppConstants.ENGINE_LLM);
        when(llmEngine.diagnose(any(), any())).thenReturn(llmResp);

        DiagnosisResponse resp = router.diagnose(new DiagnosisRequest(), Map.of());

        assertEquals("耳鼻喉科", resp.getDeptName());
        assertEquals(AppConstants.ENGINE_LLM, resp.getEngine());
    }

    @Test
    @DisplayName("模型调用异常：降级为标准就医建议，不向前端抛错")
    void shouldFallbackWhenLlmFails() {
        when(llmClient.isOffline()).thenReturn(false);
        when(llmEngine.diagnose(any(), any())).thenThrow(new LlmUnavailableException("调用超时"));

        DiagnosisResponse resp = router.diagnose(new DiagnosisRequest(), Map.of());

        assertEquals(AppConstants.ENGINE_NONE, resp.getEngine());
        assertEquals(AppConstants.TRIAGE_FALLBACK_SUGGESTION, resp.getSuggestion());
    }

    @Test
    @DisplayName("引擎标识：有大模型能力时展示 RULE+LLM，否则只展示 RULE")
    void shouldExposeEngineType() {
        when(llmClient.isAvailable()).thenReturn(true);
        assertEquals("RULE+LLM", router.engineType());

        when(llmClient.isAvailable()).thenReturn(false);
        assertEquals("RULE", router.engineType());
    }
}
