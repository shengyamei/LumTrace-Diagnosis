package org.csu.lumtrace.lumtracediagnosis.controller;

import org.csu.lumtrace.lumtracediagnosis.dto.response.DrugFoodResponse;
import org.csu.lumtrace.lumtracediagnosis.dto.response.Result;
import org.csu.lumtrace.lumtracediagnosis.entity.DrugFoodRule;
import org.csu.lumtrace.lumtracediagnosis.service.DrugFoodService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 用药-饮食禁忌查询接口（功能四）。
 * <p>
 * 需登录访问（走全局 JWT 拦截器）：
 * <ul>
 *   <li>GET /drug-food/query?name=头孢   知识库优先，未命中转大模型整理</li>
 *   <li>GET /drug-food/list              当前知识库药品清单，联调与验收用</li>
 * </ul>
 */
@RestController
@RequestMapping("/drug-food")
public class DrugFoodController {

    @Autowired
    private DrugFoodService drugFoodService;

    @GetMapping("/query")
    public Result<DrugFoodResponse> query(@RequestParam("name") String name) {
        return Result.success(drugFoodService.query(name));
    }

    @GetMapping("/list")
    public Result<List<DrugFoodRule>> list() {
        return Result.success(drugFoodService.listAll());
    }
}
