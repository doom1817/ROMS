package com.reservoir.api.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 录入监测数据请求，水位、雨量、库容至少一项非空（服务层校验）。
 *
 * @author kdoom
 */
public record MonitorDataCreateRequest(
        @NotNull(message = "水库不能为空")
        Long reservoirId,
        @Size(max = 30, message = "数据来源不能超过30字")
        String dataSource,
        @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
        LocalDateTime monitorTime,
        @DecimalMin(value = "0", message = "水位不能为负数")
        BigDecimal waterLevel,
        @DecimalMin(value = "0", message = "雨量不能为负数")
        BigDecimal rainfall,
        @DecimalMin(value = "0", message = "库容不能为负数")
        BigDecimal storageCapacity,
        @Size(max = 200, message = "备注不能超过200字")
        String remark) {
}
