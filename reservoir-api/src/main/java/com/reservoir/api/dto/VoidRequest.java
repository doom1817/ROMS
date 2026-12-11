package com.reservoir.api.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 逻辑作废请求（P1a）：作废原因必填，已作废记录再次作废返回 409。
 * 适用资源：monitor-data、hazards、warnings、inspections。
 */
public record VoidRequest(
        @NotBlank(message = "作废原因不能为空")
        @Size(max = 500, message = "作废原因不能超过500字")
        String reason) {
}
