package com.reservoir.api.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 指定水库的趋势统计响应，points 按监测时间升序、单水库范围，可直接用于折线图。
 *
 * @author kdoom
 */
public record StatisticsTrendResponse(
        Long reservoirId,
        LocalDateTime startTime,
        LocalDateTime endTime,
        List<TrendPoint> points) {

    /**
     * 单个趋势点：时间 + 水位、雨量、库容（可能为 null 的监测项）。
     */
    public record TrendPoint(LocalDateTime time, BigDecimal waterLevel, BigDecimal rainfall,
                             BigDecimal storageCapacity) {
    }
}
