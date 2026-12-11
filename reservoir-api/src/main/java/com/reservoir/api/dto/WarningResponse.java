package com.reservoir.api.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 预警响应视图，含处理人、处理结果与关联监测数据。
 *
 * @author kdoom
 */
public record WarningResponse(
        Long id,
        Long reservoirId,
        Long monitorDataId,
        String warningType,
        BigDecimal warningValue,
        BigDecimal warningThreshold,
        String warningLevel,
        String warningContent,
        String processStatus,
        Long handlerId,
        String processResult,
        LocalDateTime createTime,
        LocalDateTime processTime) {
}
