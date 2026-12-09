package org.csu.lumtrace.lumtracediagnosis.entity;

import lombok.Data;

import java.io.Serializable;

/**
 * 科室分诊规则（对应 t_dept_rule，架构说明书 2.5）
 * <p>
 * 关键词 -> 推荐科室 + 就医提示，规则命中即直接返回，不经大模型。
 */
@Data
public class DeptRule implements Serializable {
    private static final long serialVersionUID = 1L;

    private Long id;
    /** 症状关键词（交付表原始格式，顿号分隔多个同义词，如「呕吐、腹泻、腹痛」） */
    private String keyword;
    /** 推荐科室（多科室用斜杠分隔，如「急诊科/心内科」） */
    private String deptName;
    /** 就医提示 */
    private String tip;
    /** 红旗警示：1=急症需弹窗提示（成员D医学合规交付表） */
    private Integer redFlag;
}
