package com.reservoir.trigger.http;

import com.reservoir.api.dto.WarningProcessRequest;
import com.reservoir.api.dto.WarningResponse;
import com.reservoir.application.service.WarningAppService;
import com.reservoir.domain.monitor.model.entity.WarningEntity;
import com.reservoir.trigger.assembler.ApiAssemblers;
import com.reservoir.trigger.interceptor.AuthInterceptor;
import com.reservoir.types.annotations.RequireRoles;
import com.reservoir.types.common.ApiResponse;
import com.reservoir.types.common.PageResult;
import com.reservoir.types.common.RoleCodes;
import com.reservoir.types.context.LoginUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDateTime;

/**
 * 预警记录接口：分页查询与处置；处理人由服务端取当前登录用户。
 */
@Tag(name = "预警管理")
@RestController
@RequestMapping("/warnings")
public class WarningController {

    private final WarningAppService service;

    public WarningController(WarningAppService service) {
        this.service = service;
    }

    @Operation(summary = "预警分页查询", description = "按预警产生时间倒序，支持水库/状态/类型/时间范围过滤；状态：未处理/已处理，类型：水位预警/雨量预警")
    @GetMapping
    public ApiResponse<PageResult<WarningResponse>> list(
            @RequestParam(required = false) Long reservoirId,
            @RequestParam(required = false) String processStatus,
            @RequestParam(required = false) String warningType,
            @RequestParam(required = false) @DateTimeFormat(pattern = "yyyy-MM-dd HH:mm:ss") LocalDateTime startTime,
            @RequestParam(required = false) @DateTimeFormat(pattern = "yyyy-MM-dd HH:mm:ss") LocalDateTime endTime,
            @RequestParam(defaultValue = "1") long current,
            @RequestParam(defaultValue = "10") long size) {
        PageResult<WarningEntity> page = service.page(reservoirId, processStatus, warningType,
                startTime, endTime, Math.max(1, current), Math.min(Math.max(1, size), 100));
        return ApiResponse.success(ApiAssemblers.toPage(page, ApiAssemblers::toWarningResponse));
    }

    @RequireRoles({RoleCodes.ADMIN, RoleCodes.MANAGER})
    @Operation(summary = "处置预警", description = "需要 ADMIN 或 MANAGER 角色；处理人取当前登录用户，重复处理返回 409")
    @PutMapping("/{id}/process")
    public ApiResponse<Void> process(
            @PathVariable Long id,
            @Valid @RequestBody WarningProcessRequest request,
            @RequestAttribute(AuthInterceptor.ATTR_LOGIN_USER) LoginUser user) {
        service.process(id, request.result(), user.id());
        return ApiResponse.success(null);
    }
}
