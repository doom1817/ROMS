package com.reservoir.api.dto;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 隐患响应视图，含 P1 四态闭环新增字段。
 * 上报人/责任人/处理人/复核人均为用户 id，由前端结合用户信息展示。
 */
public record HazardResponse(
        Long id,
        Long reservoirId,
        Long reporterId,
        String hazardTitle,
        String hazardContent,
        String hazardLevel,
        String location,
        String processStatus,
        Long handlerId,
        String handleResult,
        LocalDateTime reportTime,
        LocalDateTime handleTime,
        String priority,
        Long assigneeId,
        LocalDateTime assignTime,
        LocalDate dueDate,
        LocalDateTime submitTime,
        Long recheckId,
        LocalDateTime recheckTime,
        String recheckResult,
        Boolean recheckPassed,
        String closeType,
        Integer version,
        String sourceType,
        Long inspectionId) {
}
