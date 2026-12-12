package com.reservoir.api.dto;

import java.time.LocalDateTime;
import java.util.List;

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
        LocalDateTime createTime,
        /** 检查项明细；列表接口也为空集合，只有详情与保存返回带明细 */
        List<InspectionItemResponse> items,
        Integer version) {
}
