package com.reservoir.api.dto;

import java.time.LocalDateTime;
import java.util.Map;

/**
 * 首页看板总览统计响应。
 * 请求参数 startTime/endTime 只过滤 monitorDataCount（为空表示统计全部时段），
 * 其余为系统当前状态计数；monitorStartTime/monitorEndTime 回显实际生效的统计范围；
 * equipmentStatusSummary 固定包含四种运行状态（无数据计 0）。
 *
 * @author kdoom
 */
public record StatisticsOverviewResponse(
        Long reservoirCount,
        Long monitorDataCount,
        LocalDateTime monitorStartTime,
        LocalDateTime monitorEndTime,
        Long unprocessedWarningCount,
        Long unprocessedHazardCount,
        Map<String, Long> equipmentStatusSummary) {
}
