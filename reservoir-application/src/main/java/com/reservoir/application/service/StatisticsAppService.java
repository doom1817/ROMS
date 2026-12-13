package com.reservoir.application.service;

import com.reservoir.api.dto.StatisticsOverviewResponse;
import com.reservoir.api.dto.StatisticsTrendResponse;
import com.reservoir.domain.equipment.adapter.repository.IEquipmentRepository;
import com.reservoir.domain.inspection.adapter.repository.IHazardRepository;
import com.reservoir.domain.monitor.adapter.repository.IMonitorDataRepository;
import com.reservoir.domain.monitor.adapter.repository.IWarningRepository;
import com.reservoir.domain.monitor.model.entity.MonitorDataEntity;
import com.reservoir.domain.reservoir.adapter.repository.IReservoirRepository;
import com.reservoir.types.exception.BusinessException;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * 统计应用服务：总览计数与单库趋势。
 * 总览中仅监测数据量随时间范围变化并在响应中回显，其余为系统当前状态计数；
 * 未处理隐患 = 状态非"已处理"；设备状态固定返回四态（无数据计 0）。
 */
@Service
public class StatisticsAppService {

    private static final int MAX_TREND_POINTS = 1000;

    private final IReservoirRepository reservoirRepository;
    private final IMonitorDataRepository monitorRepository;
    private final IWarningRepository warningRepository;
    private final IHazardRepository hazardRepository;
    private final IEquipmentRepository equipmentRepository;

    public StatisticsAppService(IReservoirRepository reservoirRepository,
                                IMonitorDataRepository monitorRepository,
                                IWarningRepository warningRepository,
                                IHazardRepository hazardRepository,
                                IEquipmentRepository equipmentRepository) {
        this.reservoirRepository = reservoirRepository;
        this.monitorRepository = monitorRepository;
        this.warningRepository = warningRepository;
        this.hazardRepository = hazardRepository;
        this.equipmentRepository = equipmentRepository;
    }

    public StatisticsOverviewResponse overview(LocalDateTime startTime, LocalDateTime endTime) {
        if (startTime != null && endTime != null && startTime.isAfter(endTime)) {
            throw new BusinessException(400, "开始时间不能晚于结束时间");
        }
        long reservoirCount = reservoirRepository.countAll();
        long monitorDataCount = monitorRepository.countPage(null, startTime, endTime);
        long unprocessedWarningCount = warningRepository.countUnprocessed();
        long unprocessedHazardCount = hazardRepository.countUnprocessed();
        Map<String, Long> equipmentStatusSummary = equipmentRepository.countByStatus();
        return new StatisticsOverviewResponse(reservoirCount, monitorDataCount, startTime, endTime,
                unprocessedWarningCount, unprocessedHazardCount, equipmentStatusSummary);
    }

    public StatisticsTrendResponse trend(Long reservoirId, LocalDateTime startTime,
                                         LocalDateTime endTime) {
        if (reservoirRepository.findById(reservoirId).isEmpty()) {
            throw new BusinessException(404, "水库不存在");
        }
        // 只传一侧时间视为参数不完整；两侧都省略则按「全部时段」返回最新 1000 个测点并标注截断
        if ((startTime == null) != (endTime == null)) {
            throw new BusinessException(400, "请求参数缺失或格式不正确");
        }
        if (startTime == null) {
            long total = monitorRepository.countPage(reservoirId, null, null);
            List<MonitorDataEntity> data = monitorRepository.findLatestTrend(reservoirId, MAX_TREND_POINTS);
            List<StatisticsTrendResponse.TrendPoint> points = toTrendPoints(data);
            LocalDateTime actualStart = points.isEmpty() ? null : points.get(0).time();
            LocalDateTime actualEnd = points.isEmpty() ? null : points.get(points.size() - 1).time();
            return new StatisticsTrendResponse(
                    reservoirId, actualStart, actualEnd, points, total > MAX_TREND_POINTS, total);
        }
        if (startTime.isAfter(endTime)) {
            throw new BusinessException(400, "开始时间不能晚于结束时间");
        }
        List<MonitorDataEntity> data = monitorRepository.findTrend(
                reservoirId, startTime, endTime, MAX_TREND_POINTS + 1);
        if (data.size() > MAX_TREND_POINTS) {
            throw new BusinessException(400,
                    "时间范围内监测数据超过1000条，请缩小时间范围");
        }
        List<StatisticsTrendResponse.TrendPoint> points = toTrendPoints(data);
        return new StatisticsTrendResponse(reservoirId, startTime, endTime, points, false, points.size());
    }

    private List<StatisticsTrendResponse.TrendPoint> toTrendPoints(List<MonitorDataEntity> data) {
        return data.stream()
                .map(item -> new StatisticsTrendResponse.TrendPoint(
                        item.getMonitorTime(), item.getWaterLevel(),
                        item.getRainfall(), item.getStorageCapacity()))
                .toList();
    }
}
