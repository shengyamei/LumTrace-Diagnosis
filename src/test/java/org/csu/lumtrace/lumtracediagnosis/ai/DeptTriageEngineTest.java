package org.csu.lumtrace.lumtracediagnosis.ai;

import org.csu.lumtrace.lumtracediagnosis.entity.DeptRule;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 分诊规则匹配单元测试（成员C / W1 验收物）。
 * <p>
 * 不依赖数据库：直接构造规则列表，验证匹配算法本身。
 * 规则格式与成员D《医学合规交付表》一致：关键词顿号分隔、red_flag 红旗标记。
 */
class DeptTriageEngineTest {

    /** 与 db/schema.sql 正式种子数据同构的最小规则集 */
    private static final List<DeptRule> RULES = List.of(
            rule("持续胸痛、压榨感、胸痛伴大汗", "急诊科/心内科", "持续胸痛伴大汗请立刻前往急诊", 1),
            rule("心慌、心跳快、胸闷", "心内科", "建议心内科评估心律情况", 0),
            rule("咳嗽咳痰、咽痛、流鼻涕", "呼吸内科", "建议呼吸内科评估呼吸道情况", 0),
            rule("咽痛伴吞咽困难", "耳鼻喉科", "吞咽受阻请尽快就诊", 1),
            rule("呕吐、腹泻、腹痛", "消化内科", "剧烈腹痛、频繁吐泻请急诊", 1),
            rule("反酸、烧心、上腹痛", "消化内科", "建议消化内科评估胃食管情况", 0),
            rule("耳鸣、听力下降", "耳鼻喉科", "耳鼻喉科评估听力情况", 0),
            rule("皮疹、皮肤瘙痒", "皮肤科", "皮肤科评估皮损情况", 0)
    );

    @Test
    @DisplayName("交付表口径：咽痛伴吞咽困难 → 耳鼻喉科，长关键词压过短词「咽痛」")
    void shouldTriageSoreThroat() {
        DeptTriageEngine.TriageResult result = DeptTriageEngine.match("咽痛伴吞咽困难", RULES);

        assertNotNull(result);
        assertEquals("耳鼻喉科", result.deptName());
        assertTrue(result.hitKeywords().contains("咽痛伴吞咽困难"));
        assertEquals("吞咽受阻请尽快就诊", result.tip());
        assertTrue(result.redFlag());
    }

    @Test
    @DisplayName("多关键词命中同一科室时得分累加")
    void shouldAccumulateScoreInSameDept() {
        DeptTriageEngine.TriageResult result = DeptTriageEngine.match("有点胸闷，还老是心慌", RULES);

        assertNotNull(result);
        assertEquals("心内科", result.deptName());
        assertEquals(List.of("胸闷", "心慌"), result.hitKeywords());
        assertEquals(4, result.score());
        assertFalse(result.redFlag());
    }

    @Test
    @DisplayName("红旗规则命中时 redFlag=true（持续胸痛 / 胸痛伴大汗）")
    void shouldMarkRedFlagWhenEmergency() {
        DeptTriageEngine.TriageResult result = DeptTriageEngine.match("突然持续胸痛，压榨感，胸痛伴大汗", RULES);

        assertNotNull(result);
        assertEquals("急诊科/心内科", result.deptName());
        assertTrue(result.redFlag());
        assertEquals(12, result.score());
    }

    @Test
    @DisplayName("红旗词命中非最高分科室时仍返回 redFlag=true（跨科室急症不丢失）")
    void shouldKeepRedFlagAcrossDepts() {
        List<DeptRule> rules = List.of(
                rule("长期反复盗汗", "感染科/全科", "建议完善筛查", 0),
                rule("血尿", "泌尿外科", "血尿需尽快线下检查", 1)
        );

        DeptTriageEngine.TriageResult result = DeptTriageEngine.match("长期反复盗汗伴血尿", rules);

        assertNotNull(result);
        assertEquals("感染科/全科", result.deptName());
        assertTrue(result.redFlag());
    }

    @Test
    @DisplayName("长关键词优先：心口疼 不应被泛化的「疼」规则抢走")
    void shouldPreferLongerKeyword() {
        List<DeptRule> rules = List.of(
                rule("疼", "全科门诊", "可以先挂全科", 0),
                rule("心口疼", "心内科", "胸闷心痛请尽快就医", 0)
        );

        DeptTriageEngine.TriageResult result = DeptTriageEngine.match("我今天心口疼得厉害", rules);

        assertNotNull(result);
        assertEquals("心内科", result.deptName());
    }

    @Test
    @DisplayName("无任何关键词命中时返回 null，交由大模型兜底")
    void shouldReturnNullWhenNoHit() {
        assertNull(DeptTriageEngine.match("最近总是丢三落四", RULES));
    }

    @Test
    @DisplayName("空主诉与空规则库安全返回 null")
    void shouldHandleEmptyInput() {
        assertNull(DeptTriageEngine.match("   ", RULES));
        assertNull(DeptTriageEngine.match(null, RULES));
        assertNull(DeptTriageEngine.match("随便说点什么", List.of()));
    }

    private static DeptRule rule(String keyword, String deptName, String tip, int redFlag) {
        DeptRule r = new DeptRule();
        r.setKeyword(keyword);
        r.setDeptName(deptName);
        r.setTip(tip);
        r.setRedFlag(redFlag);
        return r;
    }
}
