package com.reservoir.domain.monitor.model.valobj;

import java.math.BigDecimal;

/**
 * 水库预警阈值值对象。由 reservoir 域提供，monitor 域只持有副本，不修改。
 */
public record ThresholdVO(
        BigDecimal warningWaterLevel,
        BigDecimal warningRainfall,
        BigDecimal normalWaterLevel,
        BigDecimal designedCapacity) {

    public boolean hasWaterLevelThreshold() {
        return warningWaterLevel != null;
    }

    public boolean hasRainfallThreshold() {
        return warningRainfall != null;
    }
}
