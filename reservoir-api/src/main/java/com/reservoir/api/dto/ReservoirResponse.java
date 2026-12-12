package com.reservoir.api.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 水库响应视图。
 *
 * @author kdoom
 */
public record ReservoirResponse(
        Long id,
        String reservoirName,
        String location,
        String managementUnit,
        BigDecimal designedCapacity,
        BigDecimal normalWaterLevel,
        BigDecimal warningWaterLevel,
        BigDecimal guaranteeWaterLevel,
        BigDecimal warningRainfall,
        String description,
        LocalDateTime createTime,
        LocalDateTime updateTime) {
}
