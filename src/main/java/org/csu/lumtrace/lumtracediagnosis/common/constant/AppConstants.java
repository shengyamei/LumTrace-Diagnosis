package org.csu.lumtrace.lumtracediagnosis.common.constant;

/**
 * 全局常量
 */
public final class AppConstants {
    private AppConstants() {}

    /** 角色 */
    public static final String ROLE_PATIENT = "PATIENT";
    public static final String ROLE_DOCTOR = "DOCTOR";
    public static final String ROLE_ADMIN = "ADMIN";

    /** 诊断记录状态 */
    public static final String RECORD_PENDING = "PENDING";
    public static final String RECORD_REVIEWED = "REVIEWED";
    public static final String RECORD_CONFIRMED = "CONFIRMED";

    /** 报告状态 */
    public static final String REPORT_AI_ONLY = "AI_ONLY";
    public static final String REPORT_DOCTOR_REVIEWED = "DOCTOR_REVIEWED";
    public static final String REPORT_SIGNED = "SIGNED";

    /** 通用状态 */
    public static final int STATUS_DISABLED = 0;
    public static final int STATUS_ENABLED = 1;

    /** 合规文案（成员D医学合规交付表）：首页固定展示 */
    public static final String DISCLAIMER_HOME =
            "本工具仅为健康辅助参考，不能替代执业医师面诊、诊断和开具处方。";

    /** 合规文案（成员D交付表）：AI 回复末尾，分诊/报告/兜底输出统一使用 */
    public static final String DISCLAIMER_AI =
            "以上内容由 AI 生成，仅供参考，不构成诊疗意见；症状加重请及时线下就医。";

    /** 合规文案（成员D交付表）：用药结果页 */
    public static final String DISCLAIMER_DRUG =
            "禁忌信息依据公开药品说明书整理，具体用药请遵医嘱，不可自行停药或调整剂量。";

    /** 合规文案（成员D交付表）：急症拦截弹窗，红旗命中时随分诊响应返回 */
    public static final String EMERGENCY_TIP =
            "您描述的症状可能属于急症，请立即前往急诊科或拨打 120。";

    /** 敏感词命中后的标准安全话术（替代违规输出） */
    public static final String SAFE_SUGGESTION =
            "建议前往医院对应科室就诊，由医生面诊后判断。";

    /** 科室名字段被敏感词拦截后的兜底科室，保证前端仍有就诊方向可展示 */
    public static final String SAFE_DEPT_NAME = "全科医学科";

    /** 引擎类型标识：规则库命中 / 大模型兜底 / 均未命中 */
    public static final String ENGINE_RULE = "RULE";
    public static final String ENGINE_LLM = "LLM";
    public static final String ENGINE_NONE = "NONE";

    /** 规则库未命中且大模型不可用时的兜底建议（不含疾病结论） */
    public static final String TRIAGE_FALLBACK_SUGGESTION =
            "暂未匹配到推荐科室，建议前往医院导诊台或全科医学科就诊。";

    /** 模拟挂号页路径（架构说明书 4.5 功能一：【去挂号】可跳转模拟挂号页） */
    public static final String MOCK_REGISTER_PATH = "/mock-register.html";

    /** 禁忌查询结果来源：知识库命中 / 大模型整理 / 均未命中 */
    public static final String SOURCE_KB = "KB";
    public static final String SOURCE_AI = "AI";
    public static final String SOURCE_NONE = "NONE";

    /** 大模型整理结果的标识（架构说明书 4.5 功能四要求标注） */
    public static final String AI_GENERATED_NOTICE = "AI整理，仅供参考";

    /** 禁忌库未命中且 AI 不可用时的兜底话术 */
    public static final String DRUG_FOOD_FALLBACK =
            "知识库暂未收录该药品，建议咨询药师或医生后再安排饮食。";
}
