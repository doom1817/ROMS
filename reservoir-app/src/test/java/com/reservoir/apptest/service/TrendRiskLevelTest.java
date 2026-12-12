package com.reservoir.apptest.service;

import com.reservoir.domain.monitor.model.valobj.TrendHintVO;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * D-1 回归：趋势提示风险分级与落库门槛。
 * 只有外推水位达到警戒线的 HIGH_CONFIDENCE / GENERAL 才允许落库，
 * 低水位缓慢上涨（外推仍不达标）与观察态 WATCH 均不落库。
 */
class TrendRiskLevelTest {

    private TrendHintVO hint(boolean estimable, String forecast, String lower,
                             String upper, String warning) {
        java.util.function.Function<String, BigDecimal> bd =
                v -> v == null ? null : new BigDecimal(v);
        return new TrendHintVO(estimable, null, null,
                BigDecimal.valueOf(0.05), BigDecimal.ZERO, BigDecimal.valueOf(0.95), 10,
                BigDecimal.valueOf(110.0), bd.apply(forecast), bd.apply(warning), 6, "LINEAR_FALLBACK",
                BigDecimal.ZERO, bd.apply(lower), bd.apply(upper),
                LocalDateTime.of(2026, 12, 12, 0, 0), LocalDateTime.of(2026, 12, 12, 6, 0));
    }

    @Test
    void shouldNotPersistWhenForecastBelowWarning() {
        // 110.30 外推仍远低于 125.00 警戒：不得落库（原缺陷会误报）
        TrendHintVO h = hint(true, "110.30", "110.10", "110.50", "125.00");
        assertThat(h.riskLevel()).isEqualTo("NONE");
        assertThat(h.shouldPersist()).isFalse();
    }

    @Test
    void shouldPersistHighConfidenceWhenLowerBoundReachesWarning() {
        TrendHintVO h = hint(true, "125.60", "125.10", "126.10", "125.00");
        assertThat(h.riskLevel()).isEqualTo("HIGH_CONFIDENCE");
        assertThat(h.shouldPersist()).isTrue();
    }

    @Test
    void shouldPersistGeneralWhenOnlyForecastReachesWarning() {
        TrendHintVO h = hint(true, "125.40", "124.80", "126.00", "125.00");
        assertThat(h.riskLevel()).isEqualTo("GENERAL");
        assertThat(h.shouldPersist()).isTrue();
    }

    @Test
    void shouldNotPersistWatchState() {
        // 外推未达标但上界越线：仅观察，不落库
        TrendHintVO h = hint(true, "124.70", "124.30", "125.20", "125.00");
        assertThat(h.riskLevel()).isEqualTo("WATCH");
        assertThat(h.shouldPersist()).isFalse();
    }

    @Test
    void shouldNotPersistWhenUnavailable() {
        assertThat(TrendHintVO.unavailable("NO_DATA", "无数据").riskLevel()).isEqualTo("NONE");
        assertThat(TrendHintVO.unavailable("NO_DATA", "无数据").shouldPersist()).isFalse();
    }
}
