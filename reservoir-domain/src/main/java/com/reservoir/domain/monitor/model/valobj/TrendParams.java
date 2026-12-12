package com.reservoir.domain.monitor.model.valobj;

/**
 * 趋势分析参数。领域层只认这个值对象，不依赖 Spring 配置类，
 * 便于在单元测试里直接构造任意参数组合。
 *
 * <p>默认值见 docs/design/改进方案.md 表 3-1。
 */
public record TrendParams(
        int analysisHours,
        int forecastHours,
        int minSamples,
        int maxGapMinutes,
        double tau,
        double minRSquared,
        boolean slopePositiveOnly) {

    public static TrendParams defaults() {
        return new TrendParams(24, 6, 5, 180, 6.0, 0.5, true);
    }
}
