package com.reservoir.trigger.http;

import com.reservoir.api.dto.HazardCreateRequest;
import com.reservoir.api.dto.HazardProcessRequest;
import com.reservoir.api.dto.HazardResponse;
import com.reservoir.application.service.HazardAppService;
import com.reservoir.domain.inspection.model.entity.HazardEntity;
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
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 隐患管理接口：上报对所有角色开放，上报人由服务端取当前登录用户；
 * 处置限 ADMIN/MANAGER；INSPECTOR 只能查看自己上报的记录。
 */
@Tag(name = "隐患管理")
@RestController
@RequestMapping("/hazards")
public class HazardController {

    private final HazardAppService service;

    public HazardController(HazardAppService service) {
        this.service = service;
    }

    @Operation(summary = "隐患分页查询", description = "按上报时间倒序，支持水库/等级/处理状态过滤；等级：一般/较大/重大，处理状态：待处理/处理中/已处理。INSPECTOR 强制只返回本人上报的记录")
    @GetMapping
    public ApiResponse<PageResult<HazardResponse>> list(
            @RequestParam(required = false) Long reservoirId,
            @RequestParam(required = false) String hazardLevel,
            @RequestParam(required = false) String processStatus,
            @RequestParam(defaultValue = "1") long current,
            @RequestParam(defaultValue = "10") long size,
            @RequestAttribute(AuthInterceptor.ATTR_LOGIN_USER) LoginUser user) {
        PageResult<HazardEntity> page = service.page(reservoirId, hazardLevel, processStatus,
                Math.max(1, current), Math.min(Math.max(1, size), 100), user);
        return ApiResponse.success(ApiAssemblers.toPage(page, ApiAssemblers::toHazardResponse));
    }

    @Operation(summary = "隐患详情", description = "INSPECTOR 访问他人记录按不存在返回 404")
    @GetMapping("/{id}")
    public ApiResponse<HazardResponse> detail(
            @PathVariable Long id,
            @RequestAttribute(AuthInterceptor.ATTR_LOGIN_USER) LoginUser user) {
        return ApiResponse.success(ApiAssemblers.toHazardResponse(service.detail(id, user)));
    }

    @Operation(summary = "上报隐患", description = "上报人固定为当前登录用户，上报时间取服务器当前时间；等级默认一般，初始状态待处理")
    @PostMapping
    public ApiResponse<HazardResponse> create(
            @Valid @RequestBody HazardCreateRequest request,
            @RequestAttribute(AuthInterceptor.ATTR_LOGIN_USER) LoginUser user) {
        return ApiResponse.success(
                ApiAssemblers.toHazardResponse(service.create(request, user)));
    }

    @RequireRoles({RoleCodes.ADMIN, RoleCodes.MANAGER})
    @Operation(summary = "处置隐患", description = "需要 ADMIN 或 MANAGER 角色；处理人取当前登录用户。目标状态默认已处理，可为处理中（待处理→处理中→已处理，允许待处理直通已处理，不可回退）；转为已处理时处理结果必填；已处理再处理返回 409")
    @PutMapping("/{id}/process")
    public ApiResponse<Void> process(
            @PathVariable Long id,
            @Valid @RequestBody HazardProcessRequest request,
            @RequestAttribute(AuthInterceptor.ATTR_LOGIN_USER) LoginUser user) {
        service.process(id, request, user);
        return ApiResponse.success(null);
    }
}
