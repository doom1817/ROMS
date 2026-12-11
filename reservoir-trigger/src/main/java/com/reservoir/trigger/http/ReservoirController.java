package com.reservoir.trigger.http;

import com.reservoir.api.dto.ReservoirCreateRequest;
import com.reservoir.api.dto.ReservoirOption;
import com.reservoir.api.dto.ReservoirResponse;
import com.reservoir.api.dto.ReservoirUpdateRequest;
import com.reservoir.application.service.ReservoirAppService;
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

import java.util.List;

/**
 * 水库基础信息管理接口：分页查询、下拉选项、详情与维护。
 */
@Tag(name = "水库台账")
@RestController
@RequestMapping("/reservoirs")
public class ReservoirController {

    private final ReservoirAppService service;

    public ReservoirController(ReservoirAppService service) {
        this.service = service;
    }

    @Operation(summary = "水库分页列表", description = "支持名称关键字模糊查询；current 默认 1，size 默认 10、最大 100")
    @GetMapping
    public ApiResponse<PageResult<ReservoirResponse>> list(
            @RequestParam(required = false) String keyword,
            @RequestParam(defaultValue = "1") long current,
            @RequestParam(defaultValue = "10") long size) {
        return ApiResponse.success(service.page(keyword, Math.max(1, current),
                Math.min(Math.max(1, size), 100)));
    }

    @Operation(summary = "水库下拉选项", description = "返回全部水库的 id 与名称，供下拉选择")
    @GetMapping("/options")
    public ApiResponse<List<ReservoirOption>> options() {
        return ApiResponse.success(service.options());
    }

    @Operation(summary = "水库详情")
    @GetMapping("/{id}")
    public ApiResponse<ReservoirResponse> detail(@PathVariable Long id) {
        return ApiResponse.success(service.detail(id));
    }

    @RequireRoles({RoleCodes.ADMIN, RoleCodes.MANAGER})
    @Operation(summary = "新增水库", description = "需要 ADMIN 或 MANAGER 角色；含警戒水位/预警雨量阈值配置")
    @PostMapping
    public ApiResponse<ReservoirResponse> create(@Valid @RequestBody ReservoirCreateRequest request) {
        return ApiResponse.success(service.create(request));
    }

    @RequireRoles({RoleCodes.ADMIN, RoleCodes.MANAGER})
    @Operation(summary = "修改水库", description = "需要 ADMIN 或 MANAGER 角色")
    @PutMapping("/{id}")
    public ApiResponse<ReservoirResponse> update(@PathVariable Long id,
                                                 @Valid @RequestBody ReservoirUpdateRequest request) {
        return ApiResponse.success(service.update(id, request));
    }

    @RequireRoles({RoleCodes.ADMIN, RoleCodes.MANAGER})
    @Operation(summary = "删除水库", description = "需要 ADMIN 或 MANAGER 角色；存在关联数据（监测/设备/巡检/隐患/预警/AI报告）时返回 409")
    @DeleteMapping("/{id}")
    public ApiResponse<Void> delete(@PathVariable Long id) {
        service.delete(id);
        return ApiResponse.success(null);
    }
}
