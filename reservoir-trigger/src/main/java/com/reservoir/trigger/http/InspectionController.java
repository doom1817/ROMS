package com.reservoir.trigger.http;

import com.reservoir.api.dto.HazardResponse;
import com.reservoir.api.dto.InspectionCreateRequest;
import com.reservoir.api.dto.InspectionResponse;
import com.reservoir.api.dto.InspectionTransferHazardRequest;
import com.reservoir.api.dto.InspectionUpdateRequest;
import com.reservoir.api.dto.VoidRequest;
import com.reservoir.application.service.InspectionAppService;
import com.reservoir.domain.inspection.model.entity.InspectionEntity;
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
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 巡检记录接口：登记对所有角色开放，巡检人由服务端取当前登录用户；
 * INSPECTOR 只能查看/修改自己的记录；删除限 ADMIN/MANAGER。
 */
@Tag(name = "巡检管理")
@RestController
@RequestMapping("/inspections")
public class InspectionController {

    private final InspectionAppService service;

    public InspectionController(InspectionAppService service) {
        this.service = service;
    }

    @Operation(summary = "巡检分页查询", description = "按巡检时间倒序，支持水库/巡检人/状态/时间范围过滤；状态：正常/异常/无法检查。INSPECTOR 强制只返回本人记录")
    @GetMapping
    public ApiResponse<PageResult<InspectionResponse>> list(
            @RequestParam(required = false) Long reservoirId,
            @RequestParam(required = false) Long inspectorId,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) @DateTimeFormat(pattern = "yyyy-MM-dd HH:mm:ss") LocalDateTime startTime,
            @RequestParam(required = false) @DateTimeFormat(pattern = "yyyy-MM-dd HH:mm:ss") LocalDateTime endTime,
            @RequestParam(defaultValue = "1") long current,
            @RequestParam(defaultValue = "10") long size,
            @RequestAttribute(AuthInterceptor.ATTR_LOGIN_USER) LoginUser user) {
        PageResult<InspectionEntity> page = service.page(reservoirId, inspectorId, status,
                startTime, endTime, Math.max(1, current), Math.min(Math.max(1, size), 100), user);
        return ApiResponse.success(ApiAssemblers.toPage(page, ApiAssemblers::toInspectionResponse));
    }

    @Operation(summary = "按工程分区查询近期巡检", description = "按水库与检查项分区（坝体坝坡/泄水建筑物/库岸边坡/周边排水通道）一次返回含该分区检查项的近期巡检，避免 N+1 查询；INSPECTOR 仅返回本人记录")
    @GetMapping("/by-zone")
    public ApiResponse<List<InspectionResponse>> listByZone(
            @RequestParam Long reservoirId,
            @RequestParam String itemType,
            @RequestParam(defaultValue = "10") int limit,
            @RequestAttribute(AuthInterceptor.ATTR_LOGIN_USER) LoginUser user) {
        List<InspectionResponse> list = service.recentByZone(reservoirId, itemType, limit, user).stream()
                .map(z -> ApiAssemblers.toInspectionResponse(z.inspection(), z.items()))
                .toList();
        return ApiResponse.success(list);
    }

    @Operation(summary = "巡检详情", description = "返回记录及检查项明细；INSPECTOR 访问他人记录按不存在返回 404")
    @GetMapping("/{id}")
    public ApiResponse<InspectionResponse> detail(
            @PathVariable Long id,
            @RequestAttribute(AuthInterceptor.ATTR_LOGIN_USER) LoginUser user) {
        InspectionEntity record = service.detail(id, user);
        return ApiResponse.success(ApiAssemblers.toInspectionResponse(
                record, service.items(record.getId(), user)));
    }

    @Operation(summary = "登记巡检记录", description = "巡检人固定为当前登录用户，请求体中的巡检人字段会被忽略；巡检时间默认当前时间；提交检查项后主状态由检查项推导，与检查项矛盾返回 400")
    @PostMapping
    public ApiResponse<InspectionResponse> create(
            @Valid @RequestBody InspectionCreateRequest request,
            @RequestAttribute(AuthInterceptor.ATTR_LOGIN_USER) LoginUser user) {
        InspectionEntity saved = service.create(request, user);
        return ApiResponse.success(ApiAssemblers.toInspectionResponse(
                saved, service.items(saved.getId(), user)));
    }

    @Operation(summary = "修改巡检记录", description = "不改变原巡检人；items 整体替换检查项明细，为 null 表示不改；INSPECTOR 只能修改自己的记录，ADMIN/MANAGER 可修改任意记录")
    @PutMapping("/{id}")
    public ApiResponse<InspectionResponse> update(
            @PathVariable Long id,
            @Valid @RequestBody InspectionUpdateRequest request,
            @RequestAttribute(AuthInterceptor.ATTR_LOGIN_USER) LoginUser user) {
        InspectionEntity saved = service.update(id, request, user);
        return ApiResponse.success(ApiAssemblers.toInspectionResponse(
                saved, service.items(saved.getId(), user)));
    }

    @RequireRoles({RoleCodes.ADMIN, RoleCodes.MANAGER})
    @Operation(summary = "删除巡检记录", description = "需要 ADMIN 或 MANAGER 角色")
    @DeleteMapping("/{id}")
    public ApiResponse<Void> delete(@PathVariable Long id) {
        service.delete(id);
        return ApiResponse.success(null);
    }

    @RequireRoles({RoleCodes.ADMIN, RoleCodes.MANAGER})
    @Operation(summary = "作废巡检记录", description = "需要 ADMIN 或 MANAGER 角色；误报巡检逻辑作废（必须填原因），记录保留证据、列表不再计入；二次作废返回 409")
    @PostMapping("/{id}/void")
    public ApiResponse<Void> voidInspection(
            @PathVariable Long id,
            @Valid @RequestBody VoidRequest request,
            @RequestAttribute(AuthInterceptor.ATTR_LOGIN_USER) LoginUser user) {
        service.voidInspection(id, request, user);
        return ApiResponse.success(null);
    }

    @Operation(summary = "巡检异常转隐患", description = "将异常状态的巡检记录一键转为待处理隐患，自动带出异常检查项的部位与说明，INSPECTOR 仅可操作本人记录")
    @PostMapping("/{id}/transfer-hazard")
    public ApiResponse<HazardResponse> transferToHazard(
            @PathVariable Long id,
            @Valid @RequestBody(required = false) InspectionTransferHazardRequest request,
            @RequestAttribute(AuthInterceptor.ATTR_LOGIN_USER) LoginUser user) {
        return ApiResponse.success(ApiAssemblers.toHazardResponse(
                service.transferToHazard(id, request, user)));
    }
}
