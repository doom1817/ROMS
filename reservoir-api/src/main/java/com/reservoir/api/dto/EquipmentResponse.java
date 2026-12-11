package com.reservoir.api.dto;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 设备响应视图。
 *
 * @author kdoom
 */
public record EquipmentResponse(
        Long id,
        Long reservoirId,
        String equipmentName,
        String equipmentType,
        String location,
        String status,
        LocalDate purchaseDate,
        LocalDate lastMaintenanceDate,
        String description,
        LocalDateTime createTime) {
}
