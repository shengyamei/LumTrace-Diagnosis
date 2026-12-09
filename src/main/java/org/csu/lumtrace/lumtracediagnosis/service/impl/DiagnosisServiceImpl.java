package org.csu.lumtrace.lumtracediagnosis.service.impl;

import org.csu.lumtrace.lumtracediagnosis.ai.DeptTriageEngine;
import org.csu.lumtrace.lumtracediagnosis.ai.DiagnosisEngineRouter;
import org.csu.lumtrace.lumtracediagnosis.common.constant.AppConstants;
import org.csu.lumtrace.lumtracediagnosis.common.exception.BusinessException;
import org.csu.lumtrace.lumtracediagnosis.dto.request.DiagnosisRequest;
import org.csu.lumtrace.lumtracediagnosis.dto.response.DiagnosisResponse;
import org.csu.lumtrace.lumtracediagnosis.entity.DiagnosisRecord;
import org.csu.lumtrace.lumtracediagnosis.entity.DiagnosisReport;
import org.csu.lumtrace.lumtracediagnosis.filter.SensitiveWordFilter;
import org.csu.lumtrace.lumtracediagnosis.mapper.DiagnosisRecordMapper;
import org.csu.lumtrace.lumtracediagnosis.mapper.DiagnosisReportMapper;
import org.csu.lumtrace.lumtracediagnosis.service.DiagnosisService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Service
public class DiagnosisServiceImpl implements DiagnosisService {
    private static final Logger log = LoggerFactory.getLogger(DiagnosisServiceImpl.class);

    @Autowired
    private DiagnosisEngineRouter engineRouter;

    @Autowired
    private DeptTriageEngine deptTriageEngine;

    @Autowired
    private DiagnosisRecordMapper recordMapper;

    @Autowired
    private DiagnosisReportMapper reportMapper;

    @Autowired
    private SensitiveWordFilter sensitiveWordFilter;

    /** 后端 context-path（/api），用于拼模拟挂号页跳转地址 */
    @Value("${server.servlet.context-path:}")
    private String contextPath;

    @Override
    @Transactional(rollbackFor = Exception.class)
    public DiagnosisResponse diagnose(Long userId, DiagnosisRequest req) {
        List<Long> symptomIds = req.getSymptomIds() == null ? List.of() : req.getSymptomIds();
        boolean hasText = req.getSelfDescription() != null && !req.getSelfDescription().isBlank();
        if (symptomIds.isEmpty() && !hasText) {
            throw new BusinessException(400, "请输入症状描述或至少选择一个症状");
        }
        Map<Long, String> nameMap = engineRouter.resolveSymptomNames(symptomIds);
        if (!symptomIds.isEmpty() && nameMap.isEmpty()) throw new BusinessException(400, "症状ID不存在");

        // ① 规则库优先（架构说明书 2.4）：命中即直接返回，不经大模型
        // ② 未命中 → 大模型兜底（离线/无 Key 时 Router 返回 NONE 兜底，不向前端报错）
        String triageText = buildTriageText(req, nameMap);
        DeptTriageEngine.TriageResult hit = safeTriage(userId, triageText);
        DiagnosisResponse resp = hit != null ? fromTriageRule(hit) : engineRouter.diagnose(req, nameMap);

        // 合规后置过滤（架构说明书 2.4）：AI 输出所有文本字段必经敏感词拦截，且统一附带免责声明
        resp.setSuggestion(filterText(userId, "AI建议", resp.getSuggestion()));
        resp.setTip(filterText(userId, "就医提示", resp.getTip()));
        resp.setDeptName(filterDeptName(userId, resp.getDeptName()));
        resp.setDisclaimer(AppConstants.DISCLAIMER_AI);
        // 大模型/兜底路径无红旗匹配能力，统一回传 false，保证客户端判断简单
        if (resp.getRedFlag() == null) resp.setRedFlag(Boolean.FALSE);
        // 断网降级：回传当前模式，前端据此置灰「大模型」标识（说明书 4.5 基础与合规）
        resp.setOfflineMode(engineRouter.isOffline());
        // 功能一验收：【去挂号】可跳转模拟挂号页；红旗时透传标记，页面展示红色急症提示
        resp.setRegisterUrl(buildRegisterUrl(resp.getDeptName(), Boolean.TRUE.equals(resp.getRedFlag())));

        // 落库
        DiagnosisRecord record = new DiagnosisRecord();
        record.setUserId(userId);
        record.setSymptomIds(symptomIds.stream().map(String::valueOf).collect(Collectors.joining(",")));
        record.setSelfDescription(req.getSelfDescription());
        record.setAge(req.getAge());
        record.setGender(req.getGender());
        record.setAiDisease(resp.getTopDisease());
        record.setConfidence(resp.getConfidence());
        record.setAiSuggestion(resp.getSuggestion());
        record.setCandidateDiseases(serializeCandidates(resp.getCandidates()));
        record.setStatus(AppConstants.RECORD_PENDING);
        recordMapper.insert(record);
        resp.setRecordId(record.getId());

        // 自动生成诊断报告
        DiagnosisReport report = new DiagnosisReport();
        report.setRecordId(record.getId());
        report.setUserId(userId);
        // 缺陷修复（性能测试发现）：纯毫秒时间戳并发下会撞 report_no 唯一键，
        // 追加自增 recordId 后缀保证全局唯一（同一记录只生成一份报告）
        String reportNoSuffix = record.getId() == null ? "NA" : String.valueOf(record.getId());
        report.setReportNo("RPT" + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMddHHmmssSSS")) + reportNoSuffix);
        report.setContent(buildReportContent(record, resp, nameMap));
        report.setStatus(AppConstants.REPORT_AI_ONLY);
        reportMapper.insert(report);

        return resp;
    }

    /** 规则库匹配：异常不影响主链路，降级为交给大模型兜底 */
    private DeptTriageEngine.TriageResult safeTriage(Long userId, String text) {
        try {
            DeptTriageEngine.TriageResult result = deptTriageEngine.triage(text);
            if (result == null) {
                log.info("分诊规则未命中，转大模型兜底: userId={}", userId);
            } else {
                log.info("分诊规则命中: userId={}, dept={}, score={}, keywords={}",
                        userId, result.deptName(), result.score(), result.hitKeywords());
            }
            return result;
        } catch (Exception e) {
            log.warn("分诊规则匹配异常，转大模型兜底: userId={}, reason={}", userId, e.getMessage());
            return null;
        }
    }

    /** 规则命中结果 → 对外响应；疾病类字段恒为空（D2） */
    private DiagnosisResponse fromTriageRule(DeptTriageEngine.TriageResult result) {
        DiagnosisResponse resp = new DiagnosisResponse();
        resp.setDeptName(result.deptName());
        resp.setTip(result.tip());
        resp.setSuggestion(result.tip() != null && !result.tip().isBlank()
                ? result.tip() : AppConstants.SAFE_SUGGESTION);
        resp.setTopDisease(null);
        resp.setConfidence(BigDecimal.ZERO);
        resp.setSeverity(1);
        resp.setCandidates(List.of());
        resp.setEngine(AppConstants.ENGINE_RULE);
        // 红旗急症：命中任一 red_flag=1 规则时返回急症拦截话术（成员D合规文案）
        resp.setRedFlag(result.redFlag());
        resp.setEmergencyTip(result.redFlag() ? AppConstants.EMERGENCY_TIP : null);
        resp.setDisclaimer(AppConstants.DISCLAIMER_AI);
        return resp;
    }

    /** 拼模拟挂号页地址；科室名做 URL 编码，红旗时透传 redFlag=1 供页面展示急症提示 */
    private String buildRegisterUrl(String deptName, boolean redFlag) {
        String base = contextPath == null ? "" : contextPath;
        if (base.endsWith("/")) base = base.substring(0, base.length() - 1);
        String url = base + AppConstants.MOCK_REGISTER_PATH;
        if (deptName != null && !deptName.isBlank()) {
            url += "?dept=" + URLEncoder.encode(deptName, StandardCharsets.UTF_8);
            if (redFlag) url += "&redFlag=1";
        } else if (redFlag) {
            url += "?redFlag=1";
        }
        return url;
    }

    /** 分诊输入 = 症状名 + 自述；纯文本主诉时 symptomIds 为空，只拼自述 */
    private String buildTriageText(DiagnosisRequest req, Map<Long, String> nameMap) {
        StringBuilder sb = new StringBuilder();
        if (req.getSymptomIds() != null) {
            for (Long id : req.getSymptomIds()) {
                String name = nameMap.get(id);
                if (name != null && !name.isBlank()) sb.append(name).append(' ');
            }
        }
        String self = req.getSelfDescription();
        if (self != null && !self.isBlank()) sb.append(self);
        return sb.toString().trim();
    }

    /** 自由文本字段过滤：命中阻断词时整段替换为标准就医话术 */
    private String filterText(Long userId, String field, String text) {
        SensitiveWordFilter.FilterResult filtered = sensitiveWordFilter.check(text);
        if (filtered.blocked()) {
            log.warn("{}命中敏感词已拦截: userId={}, hits={}", field, userId, filtered.hitWords());
        }
        return filtered.safeText();
    }

    /** 科室名不允许出现违规表述，命中即退化为兜底科室，保证前端仍有就诊方向 */
    private String filterDeptName(Long userId, String deptName) {
        if (deptName == null || deptName.isBlank()) return deptName;
        SensitiveWordFilter.FilterResult filtered = sensitiveWordFilter.check(deptName);
        if (filtered.blocked()) {
            log.warn("科室名命中敏感词已替换: userId={}, hits={}, raw={}", userId, filtered.hitWords(), deptName);
            return AppConstants.SAFE_DEPT_NAME;
        }
        return filtered.safeText();
    }

    @Override
    public List<DiagnosisRecord> history(Long userId) {
        return recordMapper.selectByUserId(userId);
    }

    @Override
    public DiagnosisRecord getById(Long id) {
        DiagnosisRecord r = recordMapper.selectById(id);
        if (r == null) throw new BusinessException(404, "诊断记录不存在");
        return r;
    }

    /** 手写 JSON 序列化，避免 Jackson 3 包名迁移影响 */
    private String serializeCandidates(List<DiagnosisResponse.Candidate> list) {
        if (list == null || list.isEmpty()) return "[]";
        String Q = "\"";
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < list.size(); i++) {
            DiagnosisResponse.Candidate c = list.get(i);
            sb.append("{")
                    .append(Q).append("disease").append(Q).append(":")
                    .append(Q).append(escape(c.getDisease())).append(Q).append(",")
                    .append(Q).append("score").append(Q).append(":").append(c.getScore()).append(",")
                    .append(Q).append("hitSymptoms").append(Q).append(":[");
            if (c.getHitSymptoms() != null) {
                for (int j = 0; j < c.getHitSymptoms().size(); j++) {
                    if (j > 0) sb.append(',');
                    sb.append(Q).append(escape(c.getHitSymptoms().get(j))).append(Q);
                }
            }
            sb.append("]}");
            if (i < list.size() - 1) sb.append(',');
        }
        sb.append(']');
        return sb.toString();
    }

    private static String escape(String s) {
        if (s == null) return "";
        return s.replace("\\", "\\\\").replace("\"", "\\\"");
    }

    private String buildReportContent(DiagnosisRecord record, DiagnosisResponse resp, Map<Long, String> nameMap) {
        StringBuilder sb = new StringBuilder();
        // 合规（D2）：报告不得出现疾病结论，只呈现分诊科室与就医提示
        sb.append("== LumTrace 分诊报告 ==\n");
        sb.append("报告编号：见系统\n");
        String symptomText = java.util.Arrays.stream(record.getSymptomIds().split(","))
                .filter(s -> !s.isBlank())
                .map(s -> nameMap.getOrDefault(Long.valueOf(s.trim()), s))
                .collect(Collectors.joining("、"));
        sb.append("症状：").append(symptomText.isEmpty() ? "无（按主诉文本分诊）" : symptomText).append("\n");
        if (record.getSelfDescription() != null && !record.getSelfDescription().isBlank()) {
            sb.append("自述：").append(record.getSelfDescription()).append("\n");
        }
        if (resp.getDeptName() != null && !resp.getDeptName().isBlank()) {
            sb.append("推荐科室：").append(resp.getDeptName()).append("\n");
            if (resp.getTip() != null && !resp.getTip().isBlank()) {
                sb.append("就医提示：").append(resp.getTip()).append("\n");
            }
        } else {
            sb.append("推荐科室：暂未匹配到，建议前往医院导诊台或全科医学科就诊\n");
        }
        if (Boolean.TRUE.equals(resp.getRedFlag())) {
            sb.append("急症提示：").append(AppConstants.EMERGENCY_TIP).append("\n");
        }
        sb.append("建议：").append(resp.getSuggestion()).append("\n");
        sb.append("\n提示：").append(AppConstants.DISCLAIMER_AI).append("\n");
        return sb.toString();
    }
}
