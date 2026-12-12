package com.reservoir.api.dto;

import jakarta.validation.constraints.NotNull;
import java.time.LocalDate;

/** 隐患分派 / 重新分派请求。责任人与期限必填。 */
public record HazardAssignRequest(
        @NotNull(message = "责任人不能为空") Long assigneeId,
        @NotNull(message = "办理期限不能为空") LocalDate dueDate,
        String priority,
        Integer version) {

    /** 兼容未传版本的旧调用方 */
    public HazardAssignRequest(Long assigneeId, LocalDate dueDate, String priority) {
        this(assigneeId, dueDate, priority, null);
    }
}
