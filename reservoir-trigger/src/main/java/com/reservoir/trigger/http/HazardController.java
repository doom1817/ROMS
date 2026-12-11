package com.reservoir.trigger.http;

import com.reservoir.api.dto.HazardAssignRequest;
import com.reservoir.api.dto.HazardCreateRequest;
import com.reservoir.api.dto.HazardProcessRequest;
import com.reservoir.api.dto.HazardRecheckRequest;
import com.reservoir.api.dto.HazardResponse;
import com.reservoir.api.dto.HazardSubmitRequest;
import com.reservoir.api.dto.VoidRequest;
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

    @Operation(summary = "隐患分页查询", description = "按上报时间倒序，支持水库/等级/处理状态/责任人/只看逾期过滤；等级：一般/较大/重大，处理状态：待处理/处理中/待复核/已处理。INSPECTOR 只返回本人上报或指派给本人的记录")
    @GetMapping
    public ApiResponse<PageResult<HazardResponse>> list(
            @RequestParam(required = false) Long reservoirId,
            @RequestParam(required = false) String hazardLevel,
            @RequestParam(required = false) String processStatus,
            @RequestParam(required = false) Long assigneeId,
            @RequestParam(defaultValue = "false") boolean overdueOnly,
            @RequestParam(defaultValue = "1") long current,
            @RequestParam(defaultValue = "10") long size,
            @RequestAttribute(AuthInterceptor.ATTR_LOGIN_USER) LoginUser user) {
        PageResult<HazardEntity> page = service.page(reservoirId, hazardLevel, processStatus,
                assigneeId, overdueOnly, Math.max(1, current), Math.min(Math.max(1, size), 100), user);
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
    @Operation(summary = "分派隐患", description = "需要 ADMIN 或 MANAGER 角色；责任人与办理期限必填，期限不得早于今天；待处理或处理中均可分派（后者为重新分派）")
    @PostMapping("/{id}/assign")
    public ApiResponse<Void> assign(
            @PathVariable Long id,
            @Valid @RequestBody HazardAssignRequest request,
            @RequestAttribute(AuthInterceptor.ATTR_LOGIN_USER) LoginUser user) {
        service.assign(id, request, user);
        return ApiResponse.success(null);
    }

    @Operation(summary = "提交处理结果", description = "责任人本人或管理员可提交；处理中→待复核；处理结果必填")
    @PostMapping("/{id}/submit")
    public ApiResponse<Void> submit(
            @PathVariable Long id,
            @Valid @RequestBody HazardSubmitRequest request,
            @RequestAttribute(AuthInterceptor.ATTR_LOGIN_USER) LoginUser user) {
        service.submit(id, request, user);
        return ApiResponse.success(null);
    }

    @RequireRoles({RoleCodes.ADMIN, RoleCodes.MANAGER})
    @Operation(summary = "复核隐患", description = "需要 ADMIN 或 MANAGER 角色；passed=true 通过并关闭，false 退回处理中并清空提交时间")
    @PostMapping("/{id}/recheck")
    public ApiResponse<Void> recheck(
            @PathVariable Long id,
            @Valid @RequestBody HazardRecheckRequest request,
            @RequestAttribute(AuthInterceptor.ATTR_LOGIN_USER) LoginUser user) {
        service.recheck(id, request, user);
        return ApiResponse.success(null);
    }

    @RequireRoles({RoleCodes.ADMIN, RoleCodes.MANAGER})
    @Operation(summary = "处置隐患（兼容旧接口）", description = "需要 ADMIN 或 MANAGER 角色；按当前状态自动路由：待处理视为直接关闭、处理中视为提交、待复核视为复核通过")
    @PutMapping("/{id}/process")
    public ApiResponse<Void> process(
            @PathVariable Long id,
            @Valid @RequestBody HazardProcessRequest request,
            @RequestAttribute(AuthInterceptor.ATTR_LOGIN_USER) LoginUser user) {
        service.process(id, request, user);
        return ApiResponse.success(null);
    }

    @RequireRoles({RoleCodes.ADMIN, RoleCodes.MANAGER})
    @Operation(summary = "作废隐患", description = "需要 ADMIN 或 MANAGER 角色；误报隐患逻辑作废（必须填原因），记录保留证据、列表与统计不再计入；二次作废返回 409")
    @PostMapping("/{id}/void")
    public ApiResponse<Void> voidHazard(
            @PathVariable Long id,
            @Valid @RequestBody VoidRequest request,
            @RequestAttribute(AuthInterceptor.ATTR_LOGIN_USER) LoginUser user) {
        service.voidHazard(id, request, user);
        return ApiResponse.success(null);
    }
}
