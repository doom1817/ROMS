package com.reservoir.api.dto;

import jakarta.validation.constraints.Size;

/**
 * 巡检异常转隐患请求（全部字段可选，留空时由后端根据巡检记录及异常检查项自动带出）。
 */
public record InspectionTransferHazardRequest(
        @Size(max = 100, message = "隐患标题不能超过100字")
        String hazardTitle,
        String hazardLevel,
        @Size(max = 200, message = "隐患位置不能超过200字")
        String location,
        @Size(max = 500, message = "隐患内容不能超过500字")
        String hazardContent) {
}
