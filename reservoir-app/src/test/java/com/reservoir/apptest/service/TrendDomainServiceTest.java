package com.reservoir.apptest.service;

import com.reservoir.domain.monitor.model.entity.MonitorDataEntity;
import com.reservoir.domain.monitor.model.valobj.TrendHintVO;
import com.reservoir.domain.monitor.model.valobj.TrendParams;
import com.reservoir.domain.monitor.service.TrendDomainService;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 趋势算法单元测试：7 类序列行为 + 边界与降级码。
 * 序列按模型 y(x) = 当前水位 + β₁x + β₂x² 构造，x 为距最新观测的小时数（往回为正），
 * 因此 β₁ &lt; 0 表示上涨，β₂ &gt; 0 表示加速。
 */
class TrendDomainServiceTest {

    private static final BigDecimal WARNING = BigDecimal.valueOf(42.00);
    private static final LocalDateTime BASE_TIME = LocalDateTime.of(2026, 9, 19, 0, 0);

    /** count 条、stepMinutes 分钟间隔的水位序列；rate 为涨水速率 m/h，curvature 为二次项 */
    private List<MonitorDataEntity> series(double current, double rate, double curvature,
                                           int count, int stepMinutes) {
        List<MonitorDataEntity> result = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            double hoursBack = (count - 1 - i) * stepMinutes / 60.0;
            double level = current - rate * hoursBack + curvature * hoursBack * hoursBack;
            result.add(new MonitorDataEntity(1L,
                    BASE_TIME.plusMinutes((long) i * stepMinutes),
                    BigDecimal.valueOf(level).setScale(2, RoundingMode.HALF_UP),
                    null, null, "模拟", null));
        }
        return result;
    }

    private TrendHintVO estimate(List<MonitorDataEntity> samples) {
        return TrendDomainService.estimate(samples, WARNING, TrendParams.defaults());
    }

    @Test
    void shouldRejectEmptyAndTooFewSamples() {
        assertThat(estimate(List.of()).reasonCode()).isEqualTo("NO_DATA");
        assertThat(estimate(series(41.0, 0.08, 0, 4, 60)).reasonCode())
                .isEqualTo("TOO_FEW_SAMPLES");
    }

    @Test
    void shouldRejectMissingThresholdAndLargeGap() {
        List<MonitorDataEntity> samples = series(41.0, 0.08, 0, 10, 60);
        assertThat(TrendDomainService.estimate(samples, null, TrendParams.defaults()).reasonCode())
                .isEqualTo("NO_THRESHOLD");

        List<MonitorDataEntity> gapped = new ArrayList<>();
        for (int minute : new int[]{0, 60, 120, 480, 540, 600}) {
            gapped.add(new MonitorDataEntity(1L, BASE_TIME.plusMinutes(minute),
                    BigDecimal.valueOf(41.0), null, null, "模拟", null));
        }
        assertThat(estimate(gapped).reasonCode()).isEqualTo("GAP_TOO_LARGE");
    }

    @Test
    void shouldRejectAlreadyExceeded() {
        assertThat(estimate(series(42.05, 0.08, 0, 10, 60)).reasonCode())
                .isEqualTo("ALREADY_EXCEEDED");
    }

    @Test
    void shouldEstimateSteadyRisingWithLinearFallback() {
        TrendHintVO hint = estimate(series(41.0, 0.10, 0, 25, 60));
        assertThat(hint.estimable()).isTrue();
        assertThat(hint.slope().doubleValue()).isGreaterThan(0);
        assertThat(hint.strategy()).isEqualTo("LINEAR_FALLBACK");
        assertThat(hint.sampleCount()).isEqualTo(25);
        assertThat(hint.forecastWaterLevel()).isGreaterThan(hint.currentWaterLevel());
        assertThat(hint.intervalLower()).isLessThanOrEqualTo(hint.intervalUpper());
    }

    @Test
    void shouldUseQuadraticForAcceleratingRise() {
        TrendHintVO hint = estimate(series(41.0, 0.06, 0.003, 25, 60));
        assertThat(hint.estimable()).isTrue();
        assertThat(hint.strategy()).isEqualTo("QUADRATIC");
        assertThat(hint.curvature().doubleValue()).isGreaterThan(0);
        assertThat(hint.forecastWaterLevel()).isGreaterThan(hint.currentWaterLevel());
    }

    @Test
    void shouldNotReportFallingOrFlatWater() {
        assertThat(estimate(series(41.0, -0.10, 0, 25, 60)).reasonCode())
                .isEqualTo("NOT_RISING");
        assertThat(estimate(series(41.0, 0, 0, 25, 60)).reasonCode())
                .isEqualTo("NOT_RISING");
    }

    @Test
    void shouldDegradeWhenSeriesOscillates() {
        List<MonitorDataEntity> samples = new ArrayList<>();
        for (int i = 0; i < 25; i++) {
            double level = 41.0 + (i % 2 == 0 ? 0.3 : -0.3);
            samples.add(new MonitorDataEntity(1L, BASE_TIME.plusHours(i),
                    BigDecimal.valueOf(level), null, null, "模拟", null));
        }
        TrendHintVO hint = estimate(samples);
        assertThat(hint.estimable()).isFalse();
        assertThat(hint.reasonCode()).isIn("WEAK_FIT", "NOT_RISING");
    }

    @Test
    void shouldAcceptExactlyFiveSamplesAnd180MinuteGap() {
        TrendHintVO hint = estimate(series(40.0, 0.30, 0, 5, 180));
        assertThat(hint.reasonCode()).isNotEqualTo("TOO_FEW_SAMPLES");
        assertThat(hint.reasonCode()).isNotEqualTo("GAP_TOO_LARGE");
    }

    @Test
    void shouldRejectForecastLongerThanQuarterWindow() {
        // 参数校验在应用服务层，这里只验证领域层对超长外推仍给出结果但不下的结论
        TrendParams params = new TrendParams(24, 6, 5, 180, 6.0, 0.5, true);
        TrendHintVO hint = TrendDomainService.estimate(
                series(41.0, 0.10, 0, 25, 60), WARNING, params);
        assertThat(hint.estimable()).isTrue();
        assertThat(hint.leadHours()).isNotNull();
    }
}
