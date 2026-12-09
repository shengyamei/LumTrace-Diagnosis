package org.csu.lumtrace.lumtracediagnosis.ai.llm;

import org.csu.lumtrace.lumtracediagnosis.config.AiConfig;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 大模型客户端的降级路径（架构说明书「断网/无 Key 仍可用」要求）。
 * <p>
 * 不发真实网络请求：只用未配置 Key、离线开关、不可达地址三种情况验证
 * 一律转换为 {@link LlmUnavailableException}，由上层回落规则引擎。
 */
class LlmClientTest {

    private AiConfig config;

    @BeforeEach
    void setUp() {
        config = new AiConfig();
    }

    @Test
    @DisplayName("未配置 Key：isAvailable=false，调用直接抛降级异常")
    void shouldBeUnavailableWithoutKey() {
        LlmClient client = new LlmClient(config);

        assertFalse(client.isAvailable());
        LlmUnavailableException e = assertThrows(LlmUnavailableException.class, () -> client.chat("你好"));
        assertTrue(e.getMessage().contains("apiKey"));
    }

    @Test
    @DisplayName("离线模式：即使配了 Key 也不发起请求")
    void shouldNotCallWhenOffline() {
        config.setOfflineMode(true);
        config.getLlm().setApiKey("sk-test-not-real");
        LlmClient client = new LlmClient(config);

        assertTrue(client.isOffline());
        assertFalse(client.isAvailable());
        assertThrows(LlmUnavailableException.class,
                () -> client.chat(PromptTemplates.SYSTEM_PROMPT, "你好"));
    }

    @Test
    @DisplayName("网络不可达：包装为 LlmUnavailableException，不向调用方抛其它异常")
    void shouldWrapNetworkError() {
        config.getLlm().setApiKey("sk-test-not-real");
        config.getLlm().setBaseUrl("http://127.0.0.1:1/v1");
        config.getLlm().setTimeoutMs(1000);
        LlmClient client = new LlmClient(config);

        LlmUnavailableException e = assertThrows(LlmUnavailableException.class, () -> client.chat("测试"));
        assertTrue(e.getMessage().contains("大模型调用失败"));
    }
}
