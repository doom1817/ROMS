package com.reservoir.trigger.http;

import com.reservoir.api.dto.EquipmentCreateRequest;
import com.reservoir.api.dto.EquipmentResponse;
import com.reservoir.api.dto.EquipmentUpdateRequest;
import com.reservoir.application.service.EquipmentAppService;
import com.reservoir.domain.equipment.model.entity.EquipmentEntity;
import com.reservoir.trigger.assembler.ApiAssemblers;
import com.reservoir.types.annotations.RequireRoles;
import com.reservoir.types.common.ApiResponse;
import com.reservoir.types.common.PageResult;
import com.reservoir.types.common.RoleCodes;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 设备台账接口：查询与详情对所有角色开放，写操作限 ADMIN/MANAGER。
 */
@Tag(name = "设备管理")
@RestController
@RequestMapping("/equipment")
public class EquipmentController {

    private final EquipmentAppService service;

    public EquipmentController(EquipmentAppService service) {
        this.service = service;
    }

    @Operation(summary = "设备分页查询", description = "按创建时间倒序，支持水库/设备类型/运行状态过滤；运行状态：正常/故障/维修中/停用")
    @GetMapping
    public ApiResponse<PageResult<EquipmentResponse>> list(
            @RequestParam(required = false) Long reservoirId,
            @RequestParam(required = false) String equipmentType,
            @RequestParam(required = false) String status,
            @RequestParam(defaultValue = "1") long current,
            @RequestParam(defaultValue = "10") long size) {
        PageResult<EquipmentEntity> page = service.page(reservoirId, equipmentType, status,
                Math.max(1, current), Math.min(Math.max(1, size), 100));
        return ApiResponse.success(ApiAssemblers.toPage(page, ApiAssemblers::toEquipmentResponse));
    }

    @Operation(summary = "设备详情", description = "不存在的设备返回 404")
    @GetMapping("/{id}")
    public ApiResponse<EquipmentResponse> detail(@PathVariable Long id) {
        return ApiResponse.success(ApiAssemblers.toEquipmentResponse(service.detail(id)));
    }

    @RequireRoles({RoleCodes.ADMIN, RoleCodes.MANAGER})
    @Operation(summary = "新增设备", description = "需要 ADMIN 或 MANAGER 角色；运行状态默认正常，所属水库必须存在")
    @PostMapping
    public ApiResponse<EquipmentResponse> create(@Valid @RequestBody EquipmentCreateRequest request) {
        return ApiResponse.success(
                ApiAssemblers.toEquipmentResponse(service.create(request)));
    }

    @RequireRoles({RoleCodes.ADMIN, RoleCodes.MANAGER})
    @Operation(summary = "修改设备", description = "需要 ADMIN 或 MANAGER 角色；未提供的字段保持原值")
    @PutMapping("/{id}")
    public ApiResponse<EquipmentResponse> update(@PathVariable Long id,
                                                 @Valid @RequestBody EquipmentUpdateRequest request) {
        return ApiResponse.success(
                ApiAssemblers.toEquipmentResponse(service.update(id, request)));
    }

    @RequireRoles({RoleCodes.ADMIN, RoleCodes.MANAGER})
    @Operation(summary = "删除设备", description = "需要 ADMIN 或 MANAGER 角色；存在维修记录时返回 409")
    @DeleteMapping("/{id}")
    public ApiResponse<Void> delete(@PathVariable Long id) {
        service.delete(id);
        return ApiResponse.success(null);
    }
}
