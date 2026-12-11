package com.reservoir.api.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 设备维修记录响应视图。
 *
 * @author kdoom
 */
public record EquipmentMaintenanceResponse(
        Long id,
        Long equipmentId,
        LocalDateTime maintenanceTime,
        String maintenanceContent,
        String maintenancePerson,
        BigDecimal maintenanceCost,
        String remark,
        LocalDateTime createTime) {
}
