package org.csu.lumtrace.lumtracediagnosis.dto.request;

import lombok.Data;

import java.io.Serializable;
import java.util.List;

/**
 * 提交分诊请求（架构说明书 4.5 功能一）。
 * <p>
 * 产品流程以「输入一段主诉文本」为主、症状多选为辅（D9），
 * 因此不再强制 {@code symptomIds} 非空；二者至少填一项由服务层校验，
 * 便于现场直接用口语化主诉演示。
 */
@Data
public class DiagnosisRequest implements Serializable {
    /** 用户选择的症状ID（可空，为空时仅凭自述做规则分诊） */
    private List<Long> symptomIds;

    /** 自述/主诉文本（功能一主输入） */
    private String selfDescription;

    private Integer age;
    /** 0未知 1男 2女 */
    private Integer gender;
}
