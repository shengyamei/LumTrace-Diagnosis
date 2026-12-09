package org.csu.lumtrace.lumtracediagnosis.dto.response;

import lombok.Data;

import java.io.Serializable;
import java.math.BigDecimal;
import java.util.List;

/**
 * 分诊响应（架构说明书 2.4 / 4.5 功能一）。
 * <p>
 * 合规约束：说明书要求「仅输出推荐科室与就医提示，禁止输出诊断结论」，
 * 因此 {@code topDisease / confidence / candidates} 仅作为接口兼容字段保留，
 * 主链路恒为空值，不得再填充疾病结论（D2 决议）。
 */
@Data
public class DiagnosisResponse implements Serializable {
    private static final long serialVersionUID = 1L;

    /** 记录ID（保存后返回） */
    private Long recordId;
    /** 【兼容字段】疾病结论：主链路恒为 null，禁止输出（D2） */
    private String topDisease;
    /** 【兼容字段】置信度：主链路恒为 0 */
    private BigDecimal confidence;
    /** 严重度：1-轻 2-中 3-重（保留给客户端排序，不代表病情结论） */
    private Integer severity;
    /** 就医建议（已过敏感词过滤） */
    private String suggestion;
    /** 推荐就诊科室：规则库命中或大模型兜底；均未命中为 null */
    private String deptName;
    /** 分诊就医提示 */
    private String tip;
    /** 红旗警示：true 表示命中急症红旗规则，客户端应弹出急症拦截提示 */
    private Boolean redFlag;
    /** 急症拦截话术（红旗命中时返回，否则为空） */
    private String emergencyTip;
    /** 免责声明（成员D合规文案，所有AI输出必带） */
    private String disclaimer;
    /** 【兼容字段】候选疾病列表：主链路恒为空数组（D2） */
    private List<Candidate> candidates;
    /** 本次出结果的引擎：RULE 规则库命中 / LLM 大模型兜底 / NONE 均未命中 */
    private String engine;
    /** 模拟挂号页跳转地址（架构说明书 4.5 功能一：去挂号可跳转模拟挂号页） */
    private String registerUrl;
    /** 当前是否处于离线降级模式，客户端据此置灰大模型相关标识 */
    private Boolean offlineMode;

    @Data
    public static class Candidate implements Serializable {
        private String disease;
        private BigDecimal score;
        private List<String> hitSymptoms;

        public Candidate(String disease, BigDecimal score, List<String> hitSymptoms) {
            this.disease = disease;
            this.score = score;
            this.hitSymptoms = hitSymptoms;
        }
    }
}
