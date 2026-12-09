package org.csu.lumtrace.lumtracediagnosis.controller;

import org.csu.lumtrace.lumtracediagnosis.common.exception.BusinessException;
import org.csu.lumtrace.lumtracediagnosis.common.util.UserContext;
import org.csu.lumtrace.lumtracediagnosis.dto.response.Result;
import org.csu.lumtrace.lumtracediagnosis.entity.DiagnosisReport;
import org.csu.lumtrace.lumtracediagnosis.service.ReportService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/report")
public class ReportController {

    @Autowired
    private ReportService reportService;

    /** 我的报告列表 */
    @GetMapping("/my")
    public Result<List<DiagnosisReport>> my() {
        return Result.success(reportService.listByUser(UserContext.getUserId()));
    }

    /** 通过报告编号查询：本人或医生/管理员可查 */
    @GetMapping("/no/{reportNo}")
    public Result<DiagnosisReport> byNo(@PathVariable String reportNo) {
        DiagnosisReport report = reportService.getByNo(reportNo);
        if (!UserContext.getUserId().equals(report.getUserId()) && !UserContext.isDoctorOrAdmin()) {
            throw new BusinessException(403, "无权查看他人的诊断报告");
        }
        return Result.success(report);
    }

    /** 医生复核：仅医生/管理员可调用，患者不能自行标记为已复核 */
    @PostMapping("/review/{reportId}")
    public Result<DiagnosisReport> review(@PathVariable Long reportId, @RequestBody Map<String, String> body) {
        if (!UserContext.isDoctorOrAdmin()) {
            throw new BusinessException(403, "仅医生可复核报告");
        }
        String review = body.get("review");
        if (review == null || review.isBlank()) {
            throw new BusinessException(400, "复核意见不能为空");
        }
        Long doctorUserId = UserContext.getUserId();
        return Result.success(reportService.review(doctorUserId, reportId, review));
    }
}
