package com.reservoir.domain.monitor.model.valobj;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 水位趋势估计结果。estimable=false 时用 reasonCode 说明原因，不返回任何数值结论。
 * estimable=true 时 strategy 区分二次拟合与退化后的加权线性。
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
        Integer leadHours,
        String strategy,
        BigDecimal curvature,
        BigDecimal intervalLower,
        BigDecimal intervalUpper,
        LocalDateTime windowStart,
        LocalDateTime windowEnd) {

    public static TrendHintVO unavailable(String code, String text) {
        return new TrendHintVO(false, code, text, null, null, null, 0,
                null, null, null, null, null, null, null, null, null, null);
    }
}
