package com.reservoir.api.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 指定水库的趋势统计响应，points 按监测时间升序、单水库范围，可直接用于折线图。
 * 当不指定时间范围（全部时段）且数据超过 1000 条时，自动返回最新 1000 条并置 truncated = true，
 * totalCount 返回该水库有效监测总数，供前端显式提示截断。
 */
public record StatisticsTrendResponse(
        Long reservoirId,
        LocalDateTime startTime,
        LocalDateTime endTime,
        List<TrendPoint> points,
        boolean truncated,
        long totalCount) {

    public StatisticsTrendResponse(Long reservoirId, LocalDateTime startTime,
                                   LocalDateTime endTime, List<TrendPoint> points) {
        this(reservoirId, startTime, endTime, points, false, points == null ? 0L : points.size());
    }

    /**
     * 单个趋势点：时间 + 水位、雨量、库容（可能为 null 的监测项）。
     */
    public record TrendPoint(LocalDateTime time, BigDecimal waterLevel, BigDecimal rainfall,
                             BigDecimal storageCapacity) {
    }
}
