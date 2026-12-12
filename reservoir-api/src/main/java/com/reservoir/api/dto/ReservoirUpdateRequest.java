package com.reservoir.api.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;

/**
 * 修改水库请求，字段与新增一致，id 由路径参数指定。
 *
 * @author kdoom
 */
public record ReservoirUpdateRequest(
        @NotBlank(message = "水库名称不能为空")
        @Size(max = 100, message = "水库名称不能超过100字")
        String reservoirName,
        @Size(max = 200, message = "所在位置不能超过200字")
        String location,
        @Size(max = 100, message = "管理单位不能超过100字")
        String managementUnit,
        @DecimalMin(value = "0", message = "设计库容不能为负数")
        BigDecimal designedCapacity,
        @DecimalMin(value = "0", message = "正常蓄水位不能为负数")
        BigDecimal normalWaterLevel,
        @DecimalMin(value = "0", message = "警戒水位不能为负数")
        BigDecimal warningWaterLevel,
        @DecimalMin(value = "0", message = "预警雨量不能为负数")
        BigDecimal warningRainfall,
        @Size(max = 500, message = "描述不能超过500字")
        String description,
        @DecimalMin(value = "0", message = "保证水位不能为负数")
        BigDecimal guaranteeWaterLevel) {

    /** 兼容未传保证水位的旧调用方 */
    public ReservoirUpdateRequest(String reservoirName, String location, String managementUnit,
                                  BigDecimal designedCapacity, BigDecimal normalWaterLevel,
                                  BigDecimal warningWaterLevel, BigDecimal warningRainfall,
                                  String description) {
        this(reservoirName, location, managementUnit, designedCapacity, normalWaterLevel,
                warningWaterLevel, warningRainfall, description, null);
    }
}
