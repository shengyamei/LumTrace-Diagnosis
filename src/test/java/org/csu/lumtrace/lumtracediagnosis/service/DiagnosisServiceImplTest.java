package org.csu.lumtrace.lumtracediagnosis.service;

import org.csu.lumtrace.lumtracediagnosis.ai.DeptTriageEngine;
import org.csu.lumtrace.lumtracediagnosis.ai.DiagnosisEngineRouter;
import org.csu.lumtrace.lumtracediagnosis.common.constant.AppConstants;
import org.csu.lumtrace.lumtracediagnosis.common.exception.BusinessException;
import org.csu.lumtrace.lumtracediagnosis.dto.request.DiagnosisRequest;
import org.csu.lumtrace.lumtracediagnosis.dto.response.DiagnosisResponse;
import org.csu.lumtrace.lumtracediagnosis.entity.DiagnosisRecord;
import org.csu.lumtrace.lumtracediagnosis.filter.SensitiveWordFilter;
import org.csu.lumtrace.lumtracediagnosis.mapper.DiagnosisRecordMapper;
import org.csu.lumtrace.lumtracediagnosis.mapper.DiagnosisReportMapper;
import org.csu.lumtrace.lumtracediagnosis.service.impl.DiagnosisServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.DefaultResourceLoader;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 分诊主链路合规过滤（架构说明书 2.4）：建议、就医提示、科室三个字段都必须过敏感词。
 * <p>
 * 不依赖数据库与大模型：引擎、Mapper 全部 mock，词库使用真实
 * {@code classpath:filter/sensitive-words.txt}，词库被改错时本测试能发现。
 */
class DiagnosisServiceImplTest {

    private DiagnosisEngineRouter router;
    private DeptTriageEngine triageEngine;
    private DiagnosisServiceImpl service;

    @BeforeEach
    void setUp() {
        router = mock(DiagnosisEngineRouter.class);
        triageEngine = mock(DeptTriageEngine.class);
        DiagnosisRecordMapper recordMapper = mock(DiagnosisRecordMapper.class);
        DiagnosisReportMapper reportMapper = mock(DiagnosisReportMapper.class);

        SensitiveWordFilter filter = new SensitiveWordFilter(new DefaultResourceLoader());
        filter.init();

        service = new DiagnosisServiceImpl();
        ReflectionTestUtils.setField(service, "engineRouter", router);
        ReflectionTestUtils.setField(service, "deptTriageEngine", triageEngine);
        ReflectionTestUtils.setField(service, "recordMapper", recordMapper);
        ReflectionTestUtils.setField(service, "reportMapper", reportMapper);
        ReflectionTestUtils.setField(service, "sensitiveWordFilter", filter);

        when(router.resolveSymptomNames(any())).thenReturn(Map.of(1L, "咳嗽"));
        // 模拟 MyBatis 回填自增主键
        when(recordMapper.insert(any(DiagnosisRecord.class))).thenAnswer(inv -> {
            inv.getArgument(0, DiagnosisRecord.class).setId(1L);
            return 1;
        });
    }

    @Test
    @DisplayName("AI 建议含确诊/用药表述时整段替换为安全话术")
    void shouldBlockViolatingSuggestion() {
        stubResponse("已确诊为急性咽炎，建议服用头孢克肟。", "注意休息", "耳鼻喉科");

        DiagnosisResponse resp = service.diagnose(1L, request());

        assertEquals(AppConstants.SAFE_SUGGESTION, resp.getSuggestion());
    }

    @Test
    @DisplayName("就医提示含违规表述时同样被拦截")
    void shouldBlockViolatingTip() {
        stubResponse("注意休息", "回家自己买药就行", "呼吸内科");

        DiagnosisResponse resp = service.diagnose(1L, request());

        assertEquals(AppConstants.SAFE_SUGGESTION, resp.getTip());
    }

    @Test
    @DisplayName("科室名违规时退化为兜底科室，不向前端返回空科室")
    void shouldFallbackDeptName() {
        stubResponse("注意休息", "必要时及时就诊", "在家观察即可");

        DiagnosisResponse resp = service.diagnose(1L, request());

        assertEquals(AppConstants.SAFE_DEPT_NAME, resp.getDeptName());
    }

    @Test
    @DisplayName("合规输出原样保留，并统一附带免责声明")
    void shouldKeepCompliantOutput() {
        stubResponse("建议前往耳鼻喉科就诊，注意休息、多饮水。", "如持续发热请及时复诊", "耳鼻喉科");

        DiagnosisResponse resp = service.diagnose(1L, request());

        assertEquals("建议前往耳鼻喉科就诊，注意休息、多饮水。", resp.getSuggestion());
        assertEquals("如持续发热请及时复诊", resp.getTip());
        assertEquals("耳鼻喉科", resp.getDeptName());
        assertEquals(AppConstants.DISCLAIMER_AI, resp.getDisclaimer());
        assertEquals(1L, resp.getRecordId());
    }

    @Test
    @DisplayName("规则引擎未给科室时，用分诊规则库补全科室与就医提示")
    void shouldFillDeptFromTriageRules() {
        stubResponse("注意休息", null, null);
        when(triageEngine.triage("咳嗽 咳嗽三天，晚上加重"))
                .thenReturn(new DeptTriageEngine.TriageResult(
                        "呼吸内科", "持续发热或呼吸困难请及时就诊", List.of("咳嗽"), 2, false));

        DiagnosisResponse resp = service.diagnose(1L, request());

        assertEquals("呼吸内科", resp.getDeptName());
        assertEquals("持续发热或呼吸困难请及时就诊", resp.getTip());
    }

    @Test
    @DisplayName("分诊未命中时科室保持为空，不编造科室")
    void shouldLeaveDeptEmptyWhenTriageMisses() {
        stubResponse("注意休息", null, null);
        when(triageEngine.triage(anyString())).thenReturn(null);

        DiagnosisResponse resp = service.diagnose(1L, request());

        assertNull(resp.getDeptName());
        assertNull(resp.getTip());
    }

    @Test
    @DisplayName("规则库命中时优先返回规则结果，且不调用大模型兜底")
    void shouldPreferRuleHit() {
        when(triageEngine.triage(anyString())).thenReturn(new DeptTriageEngine.TriageResult(
                "耳鼻喉科", "避免辛辣刺激饮食，多饮水", List.of("咳嗽"), 2, false));

        DiagnosisResponse resp = service.diagnose(1L, request());

        assertEquals("耳鼻喉科", resp.getDeptName());
        assertEquals(AppConstants.ENGINE_RULE, resp.getEngine());
        assertEquals(Boolean.FALSE, resp.getRedFlag());
        assertNull(resp.getEmergencyTip());
        // D2：疾病类字段一律置空
        assertNull(resp.getTopDisease());
        assertTrue(resp.getCandidates().isEmpty());
        verify(router, never()).diagnose(any(), any());
    }

    @Test
    @DisplayName("红旗规则命中时返回急症标记与急症拦截话术")
    void shouldReturnEmergencyTipWhenRedFlag() {
        when(triageEngine.triage(anyString())).thenReturn(new DeptTriageEngine.TriageResult(
                "急诊科/心内科", "持续胸痛伴大汗请立刻前往急诊", List.of("持续胸痛"), 4, true));

        DiagnosisResponse resp = service.diagnose(1L, request());

        assertEquals(Boolean.TRUE, resp.getRedFlag());
        assertEquals(AppConstants.EMERGENCY_TIP, resp.getEmergencyTip());
        assertTrue(resp.getRegisterUrl().contains("redFlag=1"), "红旗命中时挂号地址需透传 redFlag=1 供页面展示急症提示");
        assertEquals(AppConstants.DISCLAIMER_AI, resp.getDisclaimer());
    }

    @Test
    @DisplayName("只有主诉文本、不选症状也能完成分诊（D9）")
    void shouldTriageByTextOnly() {
        when(triageEngine.triage("反复喉咙疼、发烧3天")).thenReturn(new DeptTriageEngine.TriageResult(
                "耳鼻喉科", "持续高热请尽快就诊", List.of("喉咙疼", "发烧"), 5, false));
        DiagnosisRequest req = new DiagnosisRequest();
        req.setSelfDescription("反复喉咙疼、发烧3天");

        DiagnosisResponse resp = service.diagnose(1L, req);

        assertEquals("耳鼻喉科", resp.getDeptName());
        assertEquals(AppConstants.ENGINE_RULE, resp.getEngine());
    }

    @Test
    @DisplayName("主诉与症状都为空时返回 400，不落库")
    void shouldRejectEmptyInput() {
        BusinessException e = assertThrows(BusinessException.class,
                () -> service.diagnose(1L, new DiagnosisRequest()));

        assertEquals(400, e.getCode());
    }

    @Test
    @DisplayName("返回模拟挂号页地址，科室名做 URL 编码")
    void shouldBuildRegisterUrl() {
        when(triageEngine.triage(anyString())).thenReturn(new DeptTriageEngine.TriageResult(
                "耳鼻喉科", "多饮水", List.of("咳嗽"), 2, false));

        DiagnosisResponse resp = service.diagnose(1L, request());

        assertEquals("/mock-register.html?dept=%E8%80%B3%E9%BC%BB%E5%96%89%E7%A7%91", resp.getRegisterUrl());
        assertEquals(Boolean.FALSE, resp.getOfflineMode());
    }

    private void stubResponse(String suggestion, String tip, String deptName) {
        DiagnosisResponse resp = new DiagnosisResponse();
        resp.setTopDisease("UNKNOWN");
        resp.setSuggestion(suggestion);
        resp.setTip(tip);
        resp.setDeptName(deptName);
        when(router.diagnose(any(), any())).thenReturn(resp);
    }

    private DiagnosisRequest request() {
        DiagnosisRequest req = new DiagnosisRequest();
        req.setSymptomIds(List.of(1L));
        req.setSelfDescription("咳嗽三天，晚上加重");
        req.setAge(30);
        req.setGender(1);
        return req;
    }
}
