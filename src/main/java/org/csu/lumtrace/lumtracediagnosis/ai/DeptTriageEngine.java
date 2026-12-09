package org.csu.lumtrace.lumtracediagnosis.ai;

import jakarta.annotation.PostConstruct;
import org.csu.lumtrace.lumtracediagnosis.entity.DeptRule;
import org.csu.lumtrace.lumtracediagnosis.mapper.DeptRuleMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 科室分诊规则匹配原型（架构说明书 2.4 规则引擎层，成员C / W1）。
 * <p>
 * 匹配策略：对用户主诉做规则库全量关键词包含判断（交付表关键词以顿号分隔多个同义词，逐词匹配），
 * 同一科室命中的关键词长度累加为得分（长关键词优先，避免「疼」压过「心口疼」），
 * 取最高分科室返回；命中规则中任一 red_flag=1 时标记红旗急症；
 * 全不命中返回 {@code null}，交由大模型兜底。
 * <p>
 * 匹配算法与数据源解耦：{@link #match(String, List)} 为纯函数，可脱离数据库单测。
 */
@Component
public class DeptTriageEngine {
    private static final Logger log = LoggerFactory.getLogger(DeptTriageEngine.class);

    @Autowired
    private DeptRuleMapper deptRuleMapper;

    /** 分诊规则缓存 */
    private List<DeptRule> rules = List.of();

    @PostConstruct
    public void init() {
        reload();
    }

    /** 规则库热更新；加载失败不影响启动，走大模型兜底 */
    public void reload() {
        try {
            List<DeptRule> loaded = deptRuleMapper.selectAll();
            this.rules = loaded == null ? List.of() : List.copyOf(loaded);
            log.info("分诊规则库加载完成: {} 条规则, {} 个科室",
                    rules.size(), rules.stream().map(DeptRule::getDeptName).distinct().count());
        } catch (Exception e) {
            log.error("分诊规则库加载失败，分诊将全部走大模型兜底", e);
        }
    }

    /** 用当前缓存的规则库做匹配 */
    public TriageResult triage(String text) {
        return match(text, rules);
    }

    /** 当前生效规则条数，供 /ai/status 与验收报告展示 */
    public int ruleCount() {
        return rules.size();
    }

    /**
     * 纯函数匹配，便于单元测试与规则库离线校验。
     *
     * @param text  用户主诉文本
     * @param rules 规则列表
     * @return 命中结果；无任何关键词命中时返回 null（调用方转向大模型兜底）
     */
    public static TriageResult match(String text, List<DeptRule> rules) {
        if (text == null || text.isBlank() || rules == null || rules.isEmpty()) {
            return null;
        }

        // 科室 -> 命中聚合（得分 / 命中词 / 红旗 / 最优提示）
        Map<String, DeptHit> deptHits = new LinkedHashMap<>();
        for (DeptRule rule : rules) {
            if (rule == null || rule.getDeptName() == null || rule.getKeyword() == null) continue;
            boolean red = rule.getRedFlag() != null && rule.getRedFlag() == 1;
            for (String keyword : splitKeywords(rule.getKeyword())) {
                if (!text.contains(keyword)) continue;
                deptHits.computeIfAbsent(rule.getDeptName(), k -> new DeptHit())
                        .add(keyword, rule.getTip(), red, text.indexOf(keyword));
            }
        }
        if (deptHits.isEmpty()) {
            return null;
        }

        Map.Entry<String, DeptHit> best = null;
        for (Map.Entry<String, DeptHit> entry : deptHits.entrySet()) {
            if (best == null || entry.getValue().score > best.getValue().score) {
                best = entry;
            }
        }
        DeptHit hit = best.getValue();
        // 红旗急症跨科室判定：任一所命中规则 red_flag=1 即为急症（合规优先），
        // 避免红旗词命中非最高分科室时随科室桶被丢弃
        boolean anyRedFlag = deptHits.values().stream().anyMatch(h -> h.redFlag);
        return new TriageResult(best.getKey(), hit.tip, hit.sortedKeywords(), hit.score, anyRedFlag);
    }

    /** 交付表关键词以顿号分隔多个同义词；兼容中文/英文逗号，去空白 */
    private static String[] splitKeywords(String keyword) {
        return Arrays.stream(keyword.split("[、，,]"))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .toArray(String[]::new);
    }

    /** 单科室命中聚合：得分累加、红旗汇总、取命中词最长规则的提示作为就医提示 */
    private static final class DeptHit {
        private int score;
        private boolean redFlag;
        private int bestKeywordLength = -1;
        private String tip;
        private final List<Hit> hits = new ArrayList<>();

        private void add(String keyword, String ruleTip, boolean red, int position) {
            score += keyword.length();
            redFlag = redFlag || red;
            if (keyword.length() > bestKeywordLength) {
                bestKeywordLength = keyword.length();
                tip = ruleTip;
            }
            hits.add(new Hit(keyword, position));
        }

        /** 按在主诉中出现的位置排序，便于前端/日志展示 */
        private List<String> sortedKeywords() {
            return hits.stream()
                    .sorted(Comparator.comparingInt(Hit::position))
                    .map(Hit::keyword)
                    .toList();
        }
    }

    private record Hit(String keyword, int position) {
    }

    /**
     * @param deptName    推荐科室
     * @param tip         就医提示
     * @param hitKeywords 命中的关键词
     * @param score       匹配得分（命中关键词长度累加）
     * @param redFlag     是否命中红旗急症（任一命中规则 red_flag=1）
     */
    public record TriageResult(String deptName, String tip, List<String> hitKeywords, int score, boolean redFlag) {
    }
}
