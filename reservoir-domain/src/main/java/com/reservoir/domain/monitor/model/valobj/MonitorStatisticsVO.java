package com.reservoir.domain.monitor.model.valobj;

import java.math.BigDecimal;

/**
 * 监测数据统计值对象：条数、最高水位、平均雨量。
 * 平均雨量由仓储层按两位小数四舍五入后返回，保证口径与页面展示一致。
 */
public record MonitorStatisticsVO(long dataCount, BigDecimal maxWaterLevel, BigDecimal averageRainfall) {
}
