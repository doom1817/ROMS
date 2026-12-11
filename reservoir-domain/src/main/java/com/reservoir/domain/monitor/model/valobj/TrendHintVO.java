package com.reservoir.domain.monitor.model.valobj;

import java.math.BigDecimal;

/**
 * 水位趋势估计结果。estimable=false 时用 reasonCode 说明原因，不返回任何数值结论。
 */
public record TrendHintVO(
        boolean estimable,
        String reasonCode,
        String reasonText,
        BigDecimal slope,
        BigDecimal intercept,
        BigDecimal rSquared,
        int sampleCount,
        BigDecimal currentWaterLevel,
        BigDecimal forecastWaterLevel,
        BigDecimal warningWaterLevel,
        Integer leadHours) {

    public static TrendHintVO unavailable(String code, String text) {
        return new TrendHintVO(false, code, text, null, null, null, 0,
                null, null, null, null);
    }
}
