package org.csu.lumtrace.lumtracediagnosis.controller;

import org.csu.lumtrace.lumtracediagnosis.ai.DeptTriageEngine;
import org.csu.lumtrace.lumtracediagnosis.ai.DiagnosisEngineRouter;
import org.csu.lumtrace.lumtracediagnosis.ai.llm.LlmClient;
import org.csu.lumtrace.lumtracediagnosis.ai.llm.LlmUnavailableException;
import org.csu.lumtrace.lumtracediagnosis.common.exception.GlobalExceptionHandler;
import org.csu.lumtrace.lumtracediagnosis.common.util.JwtUtil;
import org.csu.lumtrace.lumtracediagnosis.config.AiConfig;
import org.csu.lumtrace.lumtracediagnosis.filter.SensitiveWordFilter;
import org.csu.lumtrace.lumtracediagnosis.interceptor.AuthInterceptor;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * AI 调试与验收端点契约测试（成员C / W4）。
 * <p>
 * 覆盖 /ai/status、/ai/offline、/ai/dept-triage、/ai/smoke 四个端点的
 * 鉴权、参数校验与输出契约；不连数据库、不调大模型。
 */
class AiSmokeControllerTest {

    private static final String SECRET = "lumtrace-ai-endpoint-test-secret-0123456789";
    private static final String AUTH = "Authorization";

    private MockMvc mockMvc;
    private JwtUtil jwtUtil;
    private LlmClient llmClient;
    private DeptTriageEngine deptTriageEngine;
    private SensitiveWordFilter sensitiveWordFilter;
    private AiConfig aiConfig;

    @BeforeEach
    void setUp() {
        llmClient = mock(LlmClient.class);
        deptTriageEngine = mock(DeptTriageEngine.class);
        sensitiveWordFilter = mock(SensitiveWordFilter.class);
        DiagnosisEngineRouter engineRouter = mock(DiagnosisEngineRouter.class);
        aiConfig = mock(AiConfig.class);

        when(aiConfig.getLlm()).thenReturn(new AiConfig.Llm());
        when(engineRouter.engineType()).thenReturn("RULE");
        when(deptTriageEngine.ruleCount()).thenReturn(60);
        when(sensitiveWordFilter.blockSize()).thenReturn(42);
        when(sensitiveWordFilter.rewriteSize()).thenReturn(15);
        when(llmClient.isOffline()).thenReturn(false);
        when(llmClient.isAvailable()).thenReturn(false);

        jwtUtil = new JwtUtil();
        ReflectionTestUtils.setField(jwtUtil, "secret", SECRET);
        ReflectionTestUtils.setField(jwtUtil, "expireMinutes", 60L);
        jwtUtil.init();

        AuthInterceptor interceptor = new AuthInterceptor();
        ReflectionTestUtils.setField(interceptor, "jwtUtil", jwtUtil);
        ReflectionTestUtils.setField(interceptor, "header", AUTH);
        ReflectionTestUtils.setField(interceptor, "prefix", "Bearer ");

        AiSmokeController controller = new AiSmokeController();
        ReflectionTestUtils.setField(controller, "llmClient", llmClient);
        ReflectionTestUtils.setField(controller, "deptTriageEngine", deptTriageEngine);
        ReflectionTestUtils.setField(controller, "sensitiveWordFilter", sensitiveWordFilter);
        ReflectionTestUtils.setField(controller, "aiConfig", aiConfig);
        ReflectionTestUtils.setField(controller, "engineRouter", engineRouter);

        mockMvc = MockMvcBuilders.standaloneSetup(controller)
                .setControllerAdvice(new GlobalExceptionHandler())
                .addMappedInterceptors(new String[]{"/ai/**"}, interceptor)
                .build();
    }

    @Test
    @DisplayName("未带 Token 访问 AI 端点返回 HTTP 401")
    void shouldRejectWithoutToken() throws Exception {
        MvcResult result = mockMvc.perform(get("/ai/status")).andReturn();

        assertEquals(401, result.getResponse().getStatus());
        assertTrue(body(result).contains("\"code\":401"));
    }

    @Test
    @DisplayName("状态自检返回引擎、离线模式、规则库与词库规模")
    void shouldExposeStatus() throws Exception {
        MvcResult result = mockMvc.perform(get("/ai/status").header(AUTH, token())).andReturn();

        String body = body(result);
        assertEquals(200, result.getResponse().getStatus());
        assertTrue(body.contains("\"engine\":\"RULE\""));
        assertTrue(body.contains("\"offlineMode\":false"));
        assertTrue(body.contains("\"deptRules\":60"));
        assertTrue(body.contains("\"blockWords\":42"));
    }

    @Test
    @DisplayName("一键离线开关：调用后写入配置并返回最新状态")
    void shouldToggleOfflineMode() throws Exception {
        MvcResult result = mockMvc
                .perform(post("/ai/offline").param("on", "true").header(AUTH, token()))
                .andReturn();

        verify(aiConfig).setOfflineMode(true);
        assertTrue(body(result).contains("\"code\":200"));
    }

    @Test
    @DisplayName("离线开关缺少 on 参数返回 code=400，而不是 500")
    void shouldRequireOnParam() throws Exception {
        MvcResult result = mockMvc.perform(post("/ai/offline").header(AUTH, token())).andReturn();

        assertTrue(body(result).contains("\"code\":400"));
        assertTrue(body(result).contains("缺少必填参数"));
    }

    @Test
    @DisplayName("分诊规则命中：返回科室、提示与命中关键词")
    void shouldReturnTriageHit() throws Exception {
        when(deptTriageEngine.triage("咳嗽三天"))
                .thenReturn(new DeptTriageEngine.TriageResult(
                        "呼吸内科", "注意休息与保暖", List.of("咳嗽"), 2, false));

        MvcResult result = mockMvc.perform(get("/ai/dept-triage")
                        .param("text", "咳嗽三天")
                        .header(AUTH, token()))
                .andReturn();

        String body = body(result);
        assertTrue(body.contains("\"hit\":true"));
        assertTrue(body.contains("呼吸内科"));
    }

    @Test
    @DisplayName("分诊规则未命中：提示转大模型兜底")
    void shouldReportTriageMiss() throws Exception {
        when(deptTriageEngine.triage(anyString())).thenReturn(null);

        MvcResult result = mockMvc.perform(get("/ai/dept-triage")
                        .param("text", "最近总是丢三落四")
                        .header(AUTH, token()))
                .andReturn();

        assertTrue(body(result).contains("\"hit\":false"));
        assertTrue(body(result).contains("转大模型兜底"));
    }

    @Test
    @DisplayName("未配置 Key 时冒烟返回 success=false，不抛 500")
    void shouldReportSmokeFailureGracefully() throws Exception {
        when(llmClient.chat(anyString())).thenThrow(new LlmUnavailableException("大模型 apiKey 未配置"));

        MvcResult result = mockMvc.perform(get("/ai/smoke")
                        .param("text", "你好")
                        .header(AUTH, token()))
                .andReturn();

        String body = body(result);
        assertEquals(200, result.getResponse().getStatus());
        assertTrue(body.contains("\"success\":false"));
        assertTrue(body.contains("apiKey"));
    }

    private String token() {
        return "Bearer " + jwtUtil.generateToken(1L, "patient01", "PATIENT");
    }

    private String body(MvcResult result) throws Exception {
        return result.getResponse().getContentAsString(StandardCharsets.UTF_8);
    }
}
