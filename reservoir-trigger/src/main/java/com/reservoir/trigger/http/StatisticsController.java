package com.reservoir.trigger.http;

import com.reservoir.api.dto.StatisticsOverviewResponse;
import com.reservoir.api.dto.StatisticsTrendResponse;
import com.reservoir.application.service.StatisticsAppService;
import com.reservoir.types.annotations.RequireRoles;
import com.reservoir.types.common.ApiResponse;
import com.reservoir.types.common.RoleCodes;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.NotNull;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDateTime;

/**
 * 首页看板统计接口，需要 ADMIN 或 MANAGER 角色。
 */
@Tag(name = "统计看板")
@RestController
@RequestMapping("/statistics")
@Validated
public class StatisticsController {

    private final StatisticsAppService service;

    public StatisticsController(StatisticsAppService service) {
        this.service = service;
    }

    @RequireRoles({RoleCodes.ADMIN, RoleCodes.MANAGER})
    @Operation(summary = "系统总览统计", description = "水库数量、监测数据量、未处理预警数、未处理隐患数（待处理+处理中）、设备状态汇总（正常/故障/维修中/停用，固定四项）。时间范围 startTime/endTime 为可选，仅作用于监测数据量（空为全部时段），生效范围在响应 monitorStartTime/monitorEndTime 回显")
    @GetMapping("/overview")
    public ApiResponse<StatisticsOverviewResponse> overview(
            @RequestParam(required = false) @DateTimeFormat(pattern = "yyyy-MM-dd HH:mm:ss") LocalDateTime startTime,
            @RequestParam(required = false) @DateTimeFormat(pattern = "yyyy-MM-dd HH:mm:ss") LocalDateTime endTime) {
        return ApiResponse.success(service.overview(startTime, endTime));
    }

    @RequireRoles({RoleCodes.ADMIN, RoleCodes.MANAGER})
    @Operation(summary = "水库趋势统计", description = "指定水库的监测序列（按时间升序，水位/雨量/库容）。startTime 与 endTime 可同时省略（返回最新最多 1000 条并标注 truncated/totalCount），若指定区间且超过 1000 条返回 400")
    @GetMapping("/trend")
    public ApiResponse<StatisticsTrendResponse> trend(
            @RequestParam @NotNull(message = "水库不能为空") Long reservoirId,
            @RequestParam(required = false) @DateTimeFormat(pattern = "yyyy-MM-dd HH:mm:ss") LocalDateTime startTime,
            @RequestParam(required = false) @DateTimeFormat(pattern = "yyyy-MM-dd HH:mm:ss") LocalDateTime endTime) {
        return ApiResponse.success(service.trend(reservoirId, startTime, endTime));
    }
}
