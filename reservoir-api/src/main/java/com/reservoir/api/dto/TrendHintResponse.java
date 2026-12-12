package com.reservoir.api.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 水位趋势提示响应。estimable=false 时只有 reasonCode / reasonText 有值，
 * 其余数值字段均为 null，前端不得用上一次结果兜底。
 */
public record TrendHintResponse(
        boolean estimable,
        String reasonCode,
        String reasonText,
        /** QUADRATIC（加权二次）或 LINEAR_FALLBACK（曲率不显著退化） */
        String strategy,
        /** 涨水速率 v = −β₁，m/h */
        BigDecimal slope,
        /** β₀，当前水位估计 */
        BigDecimal intercept,
        /** β₂，曲率；退化线性时为 0 */
        BigDecimal curvature,
        BigDecimal rSquared,
        int sampleCount,
        LocalDateTime windowStart,
        LocalDateTime windowEnd,
        BigDecimal currentWaterLevel,
        BigDecimal forecastWaterLevel,
        /** 估计区间上下界，不是严格置信区间 */
        BigDecimal intervalLower,
        BigDecimal intervalUpper,
        BigDecimal warningWaterLevel,
        /** 预计多少小时后接近警戒水位 */
        Integer leadHours,
        /** 风险分级：HIGH_CONFIDENCE/GENERAL/WATCH/NONE；只有前两者落库 */
        String riskLevel) {
}
