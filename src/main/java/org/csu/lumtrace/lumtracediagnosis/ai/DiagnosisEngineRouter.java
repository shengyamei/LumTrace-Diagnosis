package org.csu.lumtrace.lumtracediagnosis.ai;

import org.csu.lumtrace.lumtracediagnosis.ai.llm.LlmClient;
import org.csu.lumtrace.lumtracediagnosis.common.constant.AppConstants;
import org.csu.lumtrace.lumtracediagnosis.dto.request.DiagnosisRequest;
import org.csu.lumtrace.lumtracediagnosis.dto.response.DiagnosisResponse;
import org.csu.lumtrace.lumtracediagnosis.entity.Symptom;
import org.csu.lumtrace.lumtracediagnosis.mapper.SymptomMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 大模型兜底器（架构说明书 2.4「规则库优先、大模型辅助增强」）。
 * <p>
 * 调用顺序由 {@link org.csu.lumtrace.lumtracediagnosis.service.impl.DiagnosisServiceImpl} 编排：
 * 先查 {@link DeptTriageEngine} 本地规则库，命中即返回、<b>不进本类</b>；
 * 只有规则未命中时才由本类调用大模型兜底。
 * <p>
 * 无 Key / 离线模式 / 超时 / 返回不可解析 → 一律返回 {@code engine=NONE} 的兜底响应，
 * <b>不向前端报错</b>（说明书「断网降级后四大功能仍可演示」）。
 * <p>
 * 合规（D2）：本类不输出任何疾病结论，仅科室 + 就医提示。
 */
@Service
@Primary
public class DiagnosisEngineRouter implements AiDiagnosisEngine {
    private static final Logger log = LoggerFactory.getLogger(DiagnosisEngineRouter.class);

    @Autowired
    private LlmDiagnosisEngine llmEngine;

    @Autowired
    private LlmClient llmClient;

    @Autowired
    private SymptomMapper symptomMapper;

    /**
     * 大模型兜底分诊。规则库未命中时才调用。
     *
     * @param request      用户请求（symptomIds 可为空，主诉走 selfDescription）
     * @param symptomNames 症状 id -> 名称，可为空 Map
     */
    @Override
    public DiagnosisResponse diagnose(DiagnosisRequest request, Map<Long, String> symptomNames) {
        if (llmClient.isOffline()) {
            log.info("离线降级模式开启，规则未命中且不调用大模型，返回兜底建议");
            return fallback("规则未命中且处于离线模式");
        }
        try {
            return llmEngine.diagnose(request, symptomNames);
        } catch (Exception e) {
            // 无 Key / 超时 / 返回不可解析 → 兜底，不向前端报错
            log.warn("大模型兜底不可用，返回标准就医建议: {}", e.getMessage());
            return fallback(e.getMessage());
        }
    }

    /** 规则未命中且无大模型可用时的最终响应：不给科室，只给就医方向 */
    private DiagnosisResponse fallback(String reason) {
        DiagnosisResponse resp = new DiagnosisResponse();
        resp.setDeptName(null);
        resp.setTip(null);
        resp.setSuggestion(AppConstants.TRIAGE_FALLBACK_SUGGESTION);
        resp.setTopDisease(null);
        resp.setConfidence(BigDecimal.ZERO);
        resp.setSeverity(1);
        resp.setCandidates(Collections.emptyList());
        resp.setEngine(AppConstants.ENGINE_NONE);
        resp.setOfflineMode(llmClient.isOffline());
        resp.setDisclaimer(AppConstants.DISCLAIMER_AI);
        log.info("分诊兜底返回: reason={}, offline={}", reason, llmClient.isOffline());
        return resp;
    }

    /** 对外的引擎说明：规则库常驻，大模型仅在可用时作为兜底 */
    @Override
    public String engineType() {
        return llmClient.isAvailable() ? AppConstants.ENGINE_RULE + "+" + AppConstants.ENGINE_LLM
                : AppConstants.ENGINE_RULE;
    }

    /** 当前是否处于离线降级模式，供 Service 层回传客户端置灰 */
    public boolean isOffline() {
        return llmClient.isOffline();
    }

    /** 将请求中的 symptomIds 解析为 id->name 映射（可为空） */
    public Map<Long, String> resolveSymptomNames(List<Long> ids) {
        if (ids == null || ids.isEmpty()) return Map.of();
        List<Symptom> list = symptomMapper.selectByIds(ids);
        return list.stream().collect(Collectors.toMap(Symptom::getId, Symptom::getName));
    }
}
