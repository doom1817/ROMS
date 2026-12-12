package com.reservoir.api.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 监测数据响应视图。
 *
 * @author kdoom
 */
public record MonitorDataResponse(
        Long id,
        Long reservoirId,
        LocalDateTime monitorTime,
        BigDecimal waterLevel,
        BigDecimal rainfall,
        BigDecimal storageCapacity,
        String dataSource,
        String remark,
        LocalDateTime createTime,
        Integer version) {
}
