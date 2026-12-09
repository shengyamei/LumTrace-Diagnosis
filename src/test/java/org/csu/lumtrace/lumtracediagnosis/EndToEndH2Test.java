package org.csu.lumtrace.lumtracediagnosis;

import com.jayway.jsonpath.JsonPath;
import org.csu.lumtrace.lumtracediagnosis.common.constant.AppConstants;
import org.csu.lumtrace.lumtracediagnosis.config.AiConfig;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ActiveProfiles;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 端到端集成测试（成员C / W4 测试交付物）。
 * <p>
 * 与 ApiContractTest（仅 Controller + mock Service）不同，本测试启动
 * <b>完整 Spring 上下文 + 随机端口 Tomcat + H2 内存库（MODE=MySQL）</b>，
 * 用 JDK HttpClient 走真实 HTTP：拦截器鉴权 → 参数校验 → 规则库查库 → 落库 → 报告生成 → 静态页。
 * <p>
 * 覆盖验收链路：
 * <ul>
 *   <li>健康检查、登录、/user/me</li>
 *   <li>功能一：纯文本 / 症状ID 两条分诊入口，规则命中 → 科室 + 挂号链接 + 免责</li>
 *   <li>断网降级：一键离线后规则仍命中、未命中 NONE 兜底不报错、恢复在线</li>
 *   <li>功能四：用药禁忌知识库命中</li>
 *   <li>模拟挂号页免登录可访问</li>
 *   <li>未登录访问受保护接口返回 401</li>
 * </ul>
 * 运行：mvn test -Dtest=EndToEndH2Test（无需本机 MySQL，也不调用外部大模型）
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("h2")
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
@SuppressWarnings("unchecked")
class EndToEndH2Test {

    @LocalServerPort
    private int port;

    @Autowired
    private AiConfig aiConfig;

    /** JUnit 默认每个用例新建实例，token 必须静态保存 */
    private static String token;

    private static final HttpClient HTTP = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .build();

    @AfterEach
    void resetOfflineMode() {
        aiConfig.setOfflineMode(false);
    }

    // ==================== 用例 ====================

    @Test
    @Order(1)
    @DisplayName("E2E-01 健康检查探活：GET /api/health 返回 UP")
    void healthIsUp() throws Exception {
        HttpResponse<String> resp = get("/api/health", false);
        assertBizOk(resp);
        assertEquals("UP", json(resp, "$.data.status"));
        assertEquals("LumTrace-Diagnosis", json(resp, "$.data.app"));
    }

    @Test
    @Order(2)
    @DisplayName("E2E-02 登录拿 token，携 token 查询 /user/me")
    void loginAndFetchMe() throws Exception {
        Map<String, Object> data = login();
        assertEquals("PATIENT", data.get("role"));

        HttpResponse<String> me = get("/api/user/me", true);
        assertBizOk(me);
        assertEquals("patient01", json(me, "$.data.username"));
        assertNull(json(me, "$.data.password"), "用户信息不得回传密码摘要");
    }

    @Test
    @Order(3)
    @DisplayName("E2E-03 功能一主链路：纯文本主诉命中规则库 → 科室/引擎/挂号链接/免责齐全，无疾病结论")
    void textOnlyTriageHitsDeptRule() throws Exception {
        ensureToken();
        HttpResponse<String> resp = post("/api/diagnosis/submit",
                "{\"selfDescription\":\"咽痛伴吞咽困难两天了\"}", true);
        assertBizOk(resp);

        assertEquals("耳鼻喉科", json(resp, "$.data.deptName"));
        assertEquals("RULE", json(resp, "$.data.engine"), "命中规则库时引擎应为 RULE，不得调大模型");
        assertEquals(Boolean.TRUE, json(resp, "$.data.redFlag"), "交付表该主诉标注红旗=是，应返回急症标记");
        assertNotNull(json(resp, "$.data.emergencyTip"), "红旗命中时必须返回急症拦截话术");
        assertEquals(AppConstants.DISCLAIMER_AI, json(resp, "$.data.disclaimer"));
        assertEquals(Boolean.FALSE, json(resp, "$.data.offlineMode"));
        assertNotNull(json(resp, "$.data.recordId"), "分诊记录应落库并返回 recordId");
        assertNotNull(json(resp, "$.data.disclaimer"), "所有输出必须带免责声明");
        assertNull(json(resp, "$.data.topDisease"), "D2 合规：主链路不得输出疾病结论");
        String registerUrl = json(resp, "$.data.registerUrl");
        assertNotNull(registerUrl, "功能一验收要求返回跳转挂号页地址");
        assertTrue(registerUrl.contains("/mock-register.html?dept="), "挂号地址应指向模拟挂号页并带科室参数");
        assertTrue(registerUrl.contains("redFlag=1"), "红旗命中时挂号地址应透传 redFlag=1，页面据此展示红色急症提示");
    }

    @Test
    @Order(4)
    @DisplayName("E2E-04 症状点选路径：先查症状字典拿 ID，再按 symptomIds 分诊命中规则")
    void symptomIdTriageHitsDeptRule() throws Exception {
        ensureToken();
        HttpResponse<String> listResp = get("/api/symptom/list", false);
        assertBizOk(listResp);
        List<Map<String, Object>> symptoms = json(listResp, "$.data");
        Long soreThroatId = symptoms.stream()
                .filter(s -> "咽痛".equals(s.get("name")))
                .map(s -> ((Number) s.get("id")).longValue())
                .findFirst()
                .orElseThrow(() -> new AssertionError("症状字典缺少「咽痛」种子数据"));

        HttpResponse<String> resp = post("/api/diagnosis/submit",
                "{\"symptomIds\":[" + soreThroatId + "]}", true);
        assertBizOk(resp);
        // 交付表中「咽痛」归属呼吸内科（咳嗽咳痰、咽痛、流鼻涕）
        assertEquals("呼吸内科", json(resp, "$.data.deptName"));
        assertEquals("RULE", json(resp, "$.data.engine"));
        assertEquals(Boolean.FALSE, json(resp, "$.data.redFlag"));
        assertNotNull(json(resp, "$.data.recordId"));
    }

    @Test
    @Order(5)
    @DisplayName("E2E-05 断网降级：一键离线后规则命中仍可用，未命中返回 NONE 兜底且不 500")
    void offlineModeKeepsRuleHitAndFallsBackGracefully() throws Exception {
        ensureToken();

        // ① 一键切离线（模拟比赛现场断网演示）
        HttpResponse<String> off = post("/api/ai/offline?on=true", null, true);
        assertBizOk(off);
        assertEquals(Boolean.TRUE, json(off, "$.data.offlineMode"));
        assertEquals(Boolean.FALSE, json(off, "$.data.llmAvailable"), "离线时大模型必须标记为不可用");
        assertEquals("RULE", json(off, "$.data.engine"), "测试环境无 Key，引擎应为 RULE");

        // ② 离线时命中规则库的主诉仍能出科室（规则优先，不依赖网络）
        HttpResponse<String> hit = post("/api/diagnosis/submit",
                "{\"selfDescription\":\"腹泻两天了，有点脱水\"}", true);
        assertBizOk(hit);
        assertEquals("消化内科", json(hit, "$.data.deptName"));
        assertEquals("RULE", json(hit, "$.data.engine"));
        assertEquals(Boolean.TRUE, json(hit, "$.data.redFlag"), "腹泻规则交付表标注红旗=是");
        assertEquals(Boolean.TRUE, json(hit, "$.data.offlineMode"));

        // ③ 离线时未命中的主诉：NONE 兜底，引导导诊台，不向前端报错
        HttpResponse<String> miss = post("/api/diagnosis/submit",
                "{\"selfDescription\":\"最近总是丢三落四\"}", true);
        assertBizOk(miss);
        assertEquals("NONE", json(miss, "$.data.engine"));
        assertNull(json(miss, "$.data.deptName"));
        String suggestion = json(miss, "$.data.suggestion");
        assertNotNull(suggestion);
        assertTrue(suggestion.contains("导诊"), "未命中时应引导至导诊台");
        assertNotNull(json(miss, "$.data.disclaimer"));
        assertNotNull(json(miss, "$.data.recordId"), "兜底结果同样应落库留痕");

        // ④ 恢复在线，状态回传正确
        HttpResponse<String> on = post("/api/ai/offline?on=false", null, true);
        assertBizOk(on);
        assertEquals(Boolean.FALSE, json(on, "$.data.offlineMode"));
    }

    @Test
    @Order(6)
    @DisplayName("E2E-06 功能四：用药禁忌查询命中本地知识库（头孢 → 头孢类抗生素）")
    void drugFoodQueryHitsKnowledgeBase() throws Exception {
        ensureToken();
        String name = URLEncoder.encode("头孢", StandardCharsets.UTF_8);
        HttpResponse<String> resp = get("/api/drug-food/query?name=" + name, true);
        assertBizOk(resp);

        assertEquals("KB", json(resp, "$.data.source"), "知识库应直接命中，不走大模型");
        assertEquals(Boolean.TRUE, json(resp, "$.data.matched"));
        assertEquals("头孢类抗生素", json(resp, "$.data.drugName"));
        assertNotNull(json(resp, "$.data.forbidFood"));
        assertNotNull(json(resp, "$.data.contraindication"), "交付表要求返回禁忌人群/疾病");
        assertEquals(AppConstants.DISCLAIMER_DRUG, json(resp, "$.data.disclaimer"));
        assertEquals(Boolean.FALSE, json(resp, "$.data.offlineMode"));
    }

    @Test
    @Order(7)
    @DisplayName("E2E-07 模拟挂号页免登录可访问（静态资源未被拦截器挡掉）")
    void mockRegisterPageIsPubliclyServed() throws Exception {
        String dept = URLEncoder.encode("耳鼻喉科", StandardCharsets.UTF_8);
        HttpResponse<String> resp = get("/api/mock-register.html?dept=" + dept + "&redFlag=1", false);

        assertEquals(200, resp.statusCode());
        String html = resp.body();
        assertNotNull(html);
        assertTrue(html.contains("模拟挂号"), "页面应包含「模拟挂号」标题");
        assertTrue(html.contains("不产生真实挂号"), "页面必须包含演示免责提示");
        assertTrue(html.contains(AppConstants.DISCLAIMER_HOME), "页面底部应展示 D 交付表首页固定免责文案");
        assertTrue(html.contains(AppConstants.EMERGENCY_TIP), "页面应内置红旗红色急症提示文案（D 合规话术）");
        assertTrue(html.contains("dept"), "页面应读取 dept 查询参数回显科室");
    }

    @Test
    @Order(8)
    @DisplayName("E2E-08 未登录访问分诊接口返回 HTTP 401")
    void protectedEndpointRejectsWithoutToken() throws Exception {
        String saved = token;
        token = null;
        try {
            HttpResponse<String> resp = post("/api/diagnosis/submit",
                    "{\"selfDescription\":\"咽痛\"}", true);
            assertEquals(401, resp.statusCode());
        } finally {
            token = saved;
        }
    }

    // ==================== 工具方法 ====================

    private String baseUrl() {
        return "http://localhost:" + port;
    }

    private Map<String, Object> login() throws Exception {
        HttpResponse<String> resp = post("/api/user/login",
                "{\"username\":\"patient01\",\"password\":\"123456\"}", false);
        assertBizOk(resp);
        token = json(resp, "$.data.token");
        assertNotNull(token, "登录必须返回 token");
        return json(resp, "$.data");
    }

    private void ensureToken() throws Exception {
        if (token == null) login();
    }

    private HttpResponse<String> get(String path, boolean withToken) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(baseUrl() + path))
                .timeout(Duration.ofSeconds(10))
                .GET();
        if (withToken && token != null) builder.header("Authorization", "Bearer " + token);
        return HTTP.send(builder.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    private HttpResponse<String> post(String path, String jsonBody, boolean withToken) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(baseUrl() + path))
                .timeout(Duration.ofSeconds(10))
                .header("Content-Type", "application/json; charset=UTF-8")
                .POST(jsonBody == null
                        ? HttpRequest.BodyPublishers.noBody()
                        : HttpRequest.BodyPublishers.ofString(jsonBody, StandardCharsets.UTF_8));
        if (withToken && token != null) builder.header("Authorization", "Bearer " + token);
        return HTTP.send(builder.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    /** 统一断言 HTTP 200 + body.code=200 */
    private static void assertBizOk(HttpResponse<String> resp) {
        assertEquals(200, resp.statusCode(), "HTTP 状态应为 200，实际 body=" + resp.body());
        Integer code = json(resp, "$.code");
        assertEquals(200, code, "业务 code 应为 200，实际 body=" + resp.body());
    }

    private static <T> T json(HttpResponse<String> resp, String path) {
        return JsonPath.read(resp.body(), path);
    }
}
