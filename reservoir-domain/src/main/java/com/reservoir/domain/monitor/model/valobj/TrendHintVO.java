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

    /**
     * 风险分级（供趋势提示落库与前端展示共用，口径见 docs/design/后端设计.md §7）。
     * <ul>
     *   <li>HIGH_CONFIDENCE：外推水位达标且区间下界也达标，高置信；</li>
     *   <li>GENERAL：外推水位达标但区间下界未达标，存在估计不确定性；</li>
     *   <li>WATCH：外推未达标但区间上界达标，仅观察不落库；</li>
     *   <li>NONE：其余情形，仅展示趋势数值不落库；</li>
     *   <li>不可估计（estimable=false）一律 NONE。</li>
     * </ul>
     */
    public String riskLevel() {
        if (!estimable || forecastWaterLevel == null || warningWaterLevel == null) {
            return "NONE";
        }
        boolean forecastReach = forecastWaterLevel.compareTo(warningWaterLevel) >= 0;
        boolean lowerReach = intervalLower != null
                && intervalLower.compareTo(warningWaterLevel) >= 0;
        boolean upperReach = intervalUpper != null
                && intervalUpper.compareTo(warningWaterLevel) >= 0;
        if (forecastReach && lowerReach) {
            return "HIGH_CONFIDENCE";
        }
        if (forecastReach) {
            return "GENERAL";
        }
        if (upperReach) {
            return "WATCH";
        }
        return "NONE";
    }

    /** 只有高置信与一般提示允许落库；观察与无风险只做前端展示 */
    public boolean shouldPersist() {
        String level = riskLevel();
        return "HIGH_CONFIDENCE".equals(level) || "GENERAL".equals(level);
    }
}
