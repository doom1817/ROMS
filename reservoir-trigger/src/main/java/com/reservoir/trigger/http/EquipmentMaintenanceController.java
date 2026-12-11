package com.reservoir.trigger.http;

import com.reservoir.api.dto.EquipmentMaintenanceCreateRequest;
import com.reservoir.api.dto.EquipmentMaintenanceResponse;
import com.reservoir.application.service.EquipmentMaintenanceAppService;
import com.reservoir.domain.equipment.model.entity.MaintenanceEntity;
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
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 设备维修记录接口（设备台账子资源）：查询对所有角色开放，写操作限 ADMIN/MANAGER。
 */
@Tag(name = "设备维修记录")
@RestController
@RequestMapping("/equipment/{equipmentId}/maintenances")
public class EquipmentMaintenanceController {

    private final EquipmentMaintenanceAppService service;

    public EquipmentMaintenanceController(EquipmentMaintenanceAppService service) {
        this.service = service;
    }

    @Operation(summary = "设备维修记录分页查询", description = "按维修时间倒序；设备不存在返回 404")
    @GetMapping
    public ApiResponse<PageResult<EquipmentMaintenanceResponse>> list(
            @PathVariable Long equipmentId,
            @RequestParam(defaultValue = "1") long current,
            @RequestParam(defaultValue = "10") long size) {
        PageResult<MaintenanceEntity> page = service.page(equipmentId,
                Math.max(1, current), Math.min(Math.max(1, size), 100));
        return ApiResponse.success(ApiAssemblers.toPage(page, ApiAssemblers::toMaintenanceResponse));
    }

    @RequireRoles({RoleCodes.ADMIN, RoleCodes.MANAGER})
    @Operation(summary = "登记设备维修记录", description = "需要 ADMIN 或 MANAGER 角色；维修时间不填默认当前时间；登记后自动把设备的最近维护日期同步为本次维修时间（仅当更晚时）")
    @PostMapping
    public ApiResponse<EquipmentMaintenanceResponse> create(
            @PathVariable Long equipmentId,
            @Valid @RequestBody EquipmentMaintenanceCreateRequest request) {
        return ApiResponse.success(
                ApiAssemblers.toMaintenanceResponse(service.create(equipmentId, request)));
    }

    @RequireRoles({RoleCodes.ADMIN, RoleCodes.MANAGER})
    @Operation(summary = "删除设备维修记录", description = "需要 ADMIN 或 MANAGER 角色；记录不属于该设备时按不存在返回 404")
    @DeleteMapping("/{id}")
    public ApiResponse<Void> delete(@PathVariable Long equipmentId, @PathVariable Long id) {
        service.delete(equipmentId, id);
        return ApiResponse.success(null);
    }
}
