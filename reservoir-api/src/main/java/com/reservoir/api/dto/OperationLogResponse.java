package com.reservoir.api.dto;

import java.time.LocalDateTime;

/** 操作日志响应（P3）。不含任何敏感字段。 */
public record OperationLogResponse(
        Long id,
        Long userId,
        String userName,
        String module,
        String action,
        String targetType,
        Long targetId,
        String detail,
        String ip,
        LocalDateTime createTime) {
}
