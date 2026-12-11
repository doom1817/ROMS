package com.reservoir.api.dto;

/**
 * 巡检检查项响应视图。
 *
 * @author kdoom
 */
public record InspectionItemResponse(
        Long id,
        String itemType,
        String result,
        String location,
        String description) {
}
