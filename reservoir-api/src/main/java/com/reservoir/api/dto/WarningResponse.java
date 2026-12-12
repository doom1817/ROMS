package com.reservoir.api.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 预警响应视图，含处理人、处理结果、关联监测数据与 P2 转隐患关联。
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
        LocalDateTime processTime,
        Long hazardId,
        String processDecision,
        Integer version,
        Integer triggerCount,
        LocalDateTime lastTriggerTime) {
}
