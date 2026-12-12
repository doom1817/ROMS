package com.reservoir.api.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 修改监测数据请求，修改后按新值重算预警。
 *
 * @author kdoom
 */
public record MonitorDataUpdateRequest(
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
        String remark,
        /** 乐观锁版本；不传则按服务端最新版本处理（向后兼容） */
        Integer version) {

    /** 兼容未传版本的旧调用方 */
    public MonitorDataUpdateRequest(Long reservoirId, String dataSource, LocalDateTime monitorTime,
                                    BigDecimal waterLevel, BigDecimal rainfall,
                                    BigDecimal storageCapacity, String remark) {
        this(reservoirId, dataSource, monitorTime, waterLevel, rainfall, storageCapacity, remark, null);
    }
}
