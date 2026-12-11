package com.reservoir.api.dto;

import java.math.BigDecimal;

/**
 * 监测数据统计响应：数据条数、最高水位、平均雨量。
 *
 * @author kdoom
 */
public record MonitorStatisticsResponse(
        long dataCount,
        BigDecimal maxWaterLevel,
        BigDecimal averageRainfall) {
}
