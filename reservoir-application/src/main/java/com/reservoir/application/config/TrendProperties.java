package com.reservoir.application.config;

import com.reservoir.domain.monitor.model.valobj.TrendParams;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 趋势分析配置，对应 application.yml 的 trend.* 前缀。
 * 参数在 application.yml 中调整即可，不需要改代码重编译。
 */
@ConfigurationProperties(prefix = "trend")
public class TrendProperties {

    private int analysisHours = 24;
    private int forecastHours = 6;
    private int minSamples = 5;
    private int maxGapMinutes = 180;
    private double tau = 6.0;
    private double minRSquared = 0.5;
    private boolean slopePositiveOnly = true;

    public TrendParams toParams() {
        return new TrendParams(analysisHours, forecastHours, minSamples,
                maxGapMinutes, tau, minRSquared, slopePositiveOnly);
    }

    public int getAnalysisHours() { return analysisHours; }
    public void setAnalysisHours(int analysisHours) { this.analysisHours = analysisHours; }

    public int getForecastHours() { return forecastHours; }
    public void setForecastHours(int forecastHours) { this.forecastHours = forecastHours; }

    public int getMinSamples() { return minSamples; }
    public void setMinSamples(int minSamples) { this.minSamples = minSamples; }

    public int getMaxGapMinutes() { return maxGapMinutes; }
    public void setMaxGapMinutes(int maxGapMinutes) { this.maxGapMinutes = maxGapMinutes; }

    public double getTau() { return tau; }
    public void setTau(double tau) { this.tau = tau; }

    public double getMinRSquared() { return minRSquared; }
    public void setMinRSquared(double minRSquared) { this.minRSquared = minRSquared; }

    public boolean isSlopePositiveOnly() { return slopePositiveOnly; }
    public void setSlopePositiveOnly(boolean slopePositiveOnly) { this.slopePositiveOnly = slopePositiveOnly; }
}
