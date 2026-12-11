package com.reservoir.trigger.http;

import com.reservoir.api.dto.OperationLogResponse;
import com.reservoir.application.service.OperationLogAppService;
import com.reservoir.domain.log.model.entity.OperationLogEntity;
import com.reservoir.trigger.assembler.ApiAssemblers;
import com.reservoir.types.annotations.RequireRoles;
import com.reservoir.types.common.ApiResponse;
import com.reservoir.types.common.PageResult;
import com.reservoir.types.common.RoleCodes;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDateTime;

/**
 * 操作日志接口（P3）。仅 ADMIN / MANAGER 可查——审计数据面向管理者，
 * 巡检人员不开放，避免看到他人全量操作轨迹。
 */
@Tag(name = "操作日志")
@RestController
@RequestMapping("/logs")
public class OperationLogController {

    private final OperationLogAppService service;

    public OperationLogController(OperationLogAppService service) {
        this.service = service;
    }

    @Operation(summary = "操作日志分页查询",
            description = "按时间倒序。targetType 取值 HAZARD/WARNING/INSPECTION/EQUIPMENT/MAINTENANCE/RESERVOIR/MONITOR_DATA/SYS_USER；"
                    + "隐患详情与预警详情传 targetType + targetId 即可拿到该记录的全过程轨迹")
    @RequireRoles({RoleCodes.ADMIN, RoleCodes.MANAGER})
    @GetMapping
    public ApiResponse<PageResult<OperationLogResponse>> list(
            @RequestParam(required = false) String targetType,
            @RequestParam(required = false) Long targetId,
            @RequestParam(required = false) Long userId,
            @RequestParam(required = false)
            @DateTimeFormat(pattern = "yyyy-MM-dd HH:mm:ss") LocalDateTime startTime,
            @RequestParam(required = false)
            @DateTimeFormat(pattern = "yyyy-MM-dd HH:mm:ss") LocalDateTime endTime,
            @RequestParam(defaultValue = "1") long current,
            @RequestParam(defaultValue = "10") long size) {
        PageResult<OperationLogEntity> page = service.page(targetType, targetId, userId,
                startTime, endTime, Math.max(1, current), Math.min(Math.max(1, size), 100));
        return ApiResponse.success(ApiAssemblers.toPage(page, this::toResponse));
    }

    private OperationLogResponse toResponse(OperationLogEntity e) {
        return new OperationLogResponse(e.getId(), e.getUserId(), e.getUserName(), e.getModule(),
                e.getAction(), e.getTargetType(), e.getTargetId(), e.getDetail(), e.getIp(),
                e.getCreateTime());
    }
}
