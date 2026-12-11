package com.reservoir.api.dto;

import java.time.LocalDateTime;

/**
 * 巡检响应视图，巡检人为用户 id，由前端结合用户信息展示。
 *
 * @author kdoom
 */
public record InspectionResponse(
        Long id,
        Long reservoirId,
        Long inspectorId,
        LocalDateTime inspectionTime,
        String inspectionContent,
        String inspectionResult,
        String status,
        String attachmentUrl,
        LocalDateTime createTime) {
}
