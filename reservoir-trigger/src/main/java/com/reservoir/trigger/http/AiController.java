package com.reservoir.trigger.http;

import com.reservoir.api.dto.AiAnswerResponse;
import com.reservoir.api.dto.AiReportResponse;
import com.reservoir.application.service.AiAppService;
import com.reservoir.domain.ai.model.entity.AiReportEntity;
import com.reservoir.trigger.assembler.ApiAssemblers;
import com.reservoir.trigger.interceptor.AuthInterceptor;
import com.reservoir.types.annotations.RequireRoles;
import com.reservoir.types.common.ApiResponse;
import com.reservoir.types.common.PageResult;
import com.reservoir.types.common.RoleCodes;
import com.reservoir.types.context.LoginUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * AI 能力接口：报告生成限 ADMIN/MANAGER，报告查询与问答对所有登录角色开放。
 * 未配置 AI Key 或调用失败时自动降级为本地报告，主流程不受影响。
 */
@Tag(name = "AI 能力")
@RestController
@RequestMapping("/ai")
@Validated
public class AiController {

    private final AiAppService service;

    public AiController(AiAppService service) {
        this.service = service;
    }

    @RequireRoles({RoleCodes.ADMIN, RoleCodes.MANAGER})
    @Operation(summary = "生成运行分析报告", description = "需要 ADMIN 或 MANAGER 角色；报告类型：日报/周报/月报。基于最近监测数据与预警记录调用大模型生成，未配置 Key、超时或调用异常时降级为本地基础报告；生成人取当前登录用户")
    @PostMapping("/reports")
    public ApiResponse<AiReportResponse> generate(
            @RequestParam @NotNull(message = "水库不能为空") Long reservoirId,
            @RequestParam(defaultValue = "日报") String reportType,
            @RequestAttribute(AuthInterceptor.ATTR_LOGIN_USER) LoginUser user) {
        return ApiResponse.success(
                ApiAssemblers.toAiReportResponse(service.generate(reservoirId, reportType, user.id())));
    }

    @Operation(summary = "运行报告分页查询", description = "按生成时间倒序，支持水库过滤（水库必须存在）")
    @GetMapping("/reports")
    public ApiResponse<PageResult<AiReportResponse>> list(
            @RequestParam @NotNull(message = "水库不能为空") Long reservoirId,
            @RequestParam(defaultValue = "1") long current,
            @RequestParam(defaultValue = "10") long size) {
        PageResult<AiReportEntity> page = service.page(reservoirId,
                Math.max(1, current), Math.min(Math.max(1, size), 100));
        return ApiResponse.success(ApiAssemblers.toPage(page, ApiAssemblers::toAiReportResponse));
    }

    @Operation(summary = "智能问答", description = "基于 function calling：模型通过服务端数据函数取数后作答，答案中的数值必须能在查询结果中找到出处，否则替换为兜底提示；问题不能为空且不超过200字")
    @PostMapping("/chat")
    public ApiResponse<AiAnswerResponse> chat(
            @RequestParam @NotNull(message = "水库不能为空") Long reservoirId,
            @RequestParam @NotBlank(message = "问题不能为空") @Size(max = 200, message = "问题不能超过200字") String question,
            @RequestAttribute(AuthInterceptor.ATTR_LOGIN_USER) LoginUser user) {
        return ApiResponse.success(service.chat(question, reservoirId, user));
    }
}
