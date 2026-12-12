package com.reservoir.domain.monitor.service;

import com.reservoir.domain.monitor.model.entity.MonitorDataEntity;
import com.reservoir.domain.monitor.model.valobj.TrendHintVO;
import com.reservoir.domain.monitor.model.valobj.TrendParams;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.List;

/**
 * 水位趋势领域服务：时间衰减加权二次拟合 + 短期外推。
 *
 * <p>纯领域实现，不依赖 Spring、仓储与 Web，可独立单元测试。
 * 关键约定（见 docs/design/改进方案.md 第 3 章）：
 * <ul>
 *   <li>自变量 x = 距当前时刻的小时数，越近 x 越小；外推未来 T 小时即 x = −T；</li>
 *   <li>权重 w = exp(−x/τ)，近期数据主导；不做等间隔插值；</li>
 *   <li>曲率不显著时退化为加权线性（strategy = LINEAR_FALLBACK），不返回空结果；</li>
 *   <li>任何不可估计情形都返回明确原因码，不返回 0 或上次结果。</li>
 * </ul>
 */
public final class TrendDomainService {

    private static final String QUADRATIC = "QUADRATIC";
    private static final String LINEAR_FALLBACK = "LINEAR_FALLBACK";
    private static final double SINGULAR_EPS = 1e-10;

    private TrendDomainService() {
    }

    /**
     * 估计趋势。samples 由调用方按水库与窗口查询，本方法内部再做一次时间升序防御性排序。
     */
    public static TrendHintVO estimate(List<MonitorDataEntity> raw,
                                BigDecimal warningWaterLevel,
                                TrendParams params) {
        if (raw == null || raw.isEmpty()) {
            return TrendHintVO.unavailable("NO_DATA", "窗口内没有水位数据");
        }

        List<MonitorDataEntity> samples = raw.stream()
                .filter(e -> e.getWaterLevel() != null && e.getMonitorTime() != null)
                .sorted(Comparator.comparing(MonitorDataEntity::getMonitorTime))
                .toList();
        int n = samples.size();
        if (n < params.minSamples()) {
            return TrendHintVO.unavailable("TOO_FEW_SAMPLES", "有效样本不足，暂不估计");
        }
        if (warningWaterLevel == null) {
            return TrendHintVO.unavailable("NO_THRESHOLD", "水库未设置警戒水位");
        }
        for (int i = 1; i < n; i++) {
            long gapMinutes = Duration.between(
                    samples.get(i - 1).getMonitorTime(), samples.get(i).getMonitorTime()).toMinutes();
            if (gapMinutes > params.maxGapMinutes()) {
                return TrendHintVO.unavailable("GAP_TOO_LARGE", "观测间隔过大，暂不估计");
            }
        }

        BigDecimal current = samples.get(n - 1).getWaterLevel();
        double currentValue = current.doubleValue();
        double warning = warningWaterLevel.doubleValue();
        if (currentValue >= warning) {
            return TrendHintVO.unavailable("ALREADY_EXCEEDED", "当前水位已达警戒线");
        }

        LocalDateTime now = samples.get(n - 1).getMonitorTime();
        double[] xs = new double[n];
        double[] ys = new double[n];
        double[] ws = new double[n];
        for (int i = 0; i < n; i++) {
            xs[i] = Duration.between(samples.get(i).getMonitorTime(), now).toMillis() / 3_600_000.0;
            ys[i] = samples.get(i).getWaterLevel().doubleValue();
            ws[i] = Math.exp(-xs[i] / params.tau());
        }

        Fit quadratic = fit(xs, ys, ws, 2);
        Fit linear = fit(xs, ys, ws, 1);
        Fit chosen;
        String strategy;
        if (quadratic != null && !shouldFallBack(quadratic, linear, n)) {
            chosen = quadratic;
            strategy = QUADRATIC;
        } else if (linear != null) {
            chosen = linear;
            strategy = LINEAR_FALLBACK;
        } else {
            return TrendHintVO.unavailable("WEAK_FIT", "数据波动较大，趋势不明显");
        }

        if (chosen.rSquared() < params.minRSquared()) {
            return TrendHintVO.unavailable("WEAK_FIT", "数据波动较大，趋势不明显");
        }

        double[] beta = chosen.beta();
        double rate = -beta[1];
        if (params.slopePositiveOnly() && rate <= 0) {
            return TrendHintVO.unavailable("NOT_RISING", "水位未呈上涨趋势");
        }

        double futureX = -params.forecastHours();
        double forecast = predict(beta, futureX);
        double[] h = powers(futureX, beta.length);
        double leverage = quadraticForm(h, chosen.inverse());
        double variance = chosen.ssr() / Math.max(1, n - beta.length);
        double delta = 1.96 * Math.sqrt(Math.max(0, variance * (1 + leverage)));
        int leadHours = (int) Math.floor((warning - currentValue) / rate);

        return new TrendHintVO(
                true, null, null,
                scale(rate, 3), scale(beta[0], 3), scale(chosen.rSquared(), 3), n,
                scale(currentValue, 2), scale(forecast, 2),
                warningWaterLevel.setScale(2, RoundingMode.HALF_UP), leadHours,
                strategy,
                scale(beta.length > 2 ? beta[2] : 0, 4),
                scale(forecast - delta, 2), scale(forecast + delta, 2),
                samples.get(0).getMonitorTime(), samples.get(n - 1).getMonitorTime());
    }

    /** 曲率显著性不足或线性拟合同样好时退化为线性，防止二次项过拟合 */
    private static boolean shouldFallBack(Fit quadratic, Fit linear, int sampleCount) {
        if (sampleCount < 6) {
            return true;
        }
        double residualVariance = quadratic.ssr() / Math.max(1, sampleCount - 3);
        double curvatureSe = Math.sqrt(Math.max(0, residualVariance * quadratic.inverse()[2][2]));
        boolean insignificant = curvatureSe <= 0
                || Math.abs(quadratic.beta()[2]) / curvatureSe < 2.0;
        boolean notBetter = linear != null && linear.rSquared() >= quadratic.rSquared() - 0.02;
        return insignificant || notBetter;
    }

    /** 解加权正规方程 (XᵀWX)β = XᵀWy，并给出 (XᵀWX)⁻¹ 用于预测区间 */
    private static Fit fit(double[] xs, double[] ys, double[] ws, int degree) {
        int p = degree + 1;
        double[][] info = new double[p][p];
        double[] rhs = new double[p];
        for (int i = 0; i < xs.length; i++) {
            double[] basis = powers(xs[i], p);
            for (int r = 0; r < p; r++) {
                rhs[r] += ws[i] * basis[r] * ys[i];
                for (int c = 0; c < p; c++) {
                    info[r][c] += ws[i] * basis[r] * basis[c];
                }
            }
        }
        double[][] inverse = inverse(info);
        if (inverse == null) {
            return null;
        }
        double[] beta = new double[p];
        for (int r = 0; r < p; r++) {
            for (int c = 0; c < p; c++) {
                beta[r] += inverse[r][c] * rhs[c];
            }
        }

        double sumW = 0, weightedY = 0;
        for (int i = 0; i < xs.length; i++) {
            sumW += ws[i];
            weightedY += ws[i] * ys[i];
        }
        double meanY = weightedY / sumW;
        double ssr = 0, sst = 0;
        for (int i = 0; i < xs.length; i++) {
            double residual = ys[i] - predict(beta, xs[i]);
            ssr += ws[i] * residual * residual;
            double deviation = ys[i] - meanY;
            sst += ws[i] * deviation * deviation;
        }
        double rSquared = sst < 1e-12 ? 1.0 : 1 - ssr / sst;
        return new Fit(beta, rSquared, inverse, ssr, degree);
    }

    private static double predict(double[] beta, double x) {
        double result = 0;
        double power = 1;
        for (double coefficient : beta) {
            result += coefficient * power;
            power *= x;
        }
        return result;
    }

    private static double[] powers(double x, int count) {
        double[] result = new double[count];
        double power = 1;
        for (int i = 0; i < count; i++) {
            result[i] = power;
            power *= x;
        }
        return result;
    }

    private static double quadraticForm(double[] h, double[][] matrix) {
        double result = 0;
        for (int i = 0; i < h.length; i++) {
            for (int j = 0; j < h.length; j++) {
                result += h[i] * matrix[i][j] * h[j];
            }
        }
        return result;
    }

    /** 高斯-约当求逆（带主元选择），奇异时返回 null */
    private static double[][] inverse(double[][] source) {
        int n = source.length;
        double[][] augmented = new double[n][2 * n];
        for (int i = 0; i < n; i++) {
            System.arraycopy(source[i], 0, augmented[i], 0, n);
            augmented[i][n + i] = 1.0;
        }
        for (int col = 0; col < n; col++) {
            int pivot = col;
            for (int r = col + 1; r < n; r++) {
                if (Math.abs(augmented[r][col]) > Math.abs(augmented[pivot][col])) {
                    pivot = r;
                }
            }
            if (Math.abs(augmented[pivot][col]) < SINGULAR_EPS) {
                return null;
            }
            if (pivot != col) {
                double[] swap = augmented[pivot];
                augmented[pivot] = augmented[col];
                augmented[col] = swap;
            }
            double divisor = augmented[col][col];
            for (int c = 0; c < 2 * n; c++) {
                augmented[col][c] /= divisor;
            }
            for (int r = 0; r < n; r++) {
                if (r == col) {
                    continue;
                }
                double factor = augmented[r][col];
                if (factor == 0) {
                    continue;
                }
                for (int c = 0; c < 2 * n; c++) {
                    augmented[r][c] -= factor * augmented[col][c];
                }
            }
        }
        double[][] result = new double[n][n];
        for (int i = 0; i < n; i++) {
            System.arraycopy(augmented[i], n, result[i], 0, n);
        }
        return result;
    }

    private static BigDecimal scale(double value, int scale) {
        return BigDecimal.valueOf(value).setScale(scale, RoundingMode.HALF_UP);
    }

    private record Fit(double[] beta, double rSquared, double[][] inverse, double ssr, int degree) {
    }
}
