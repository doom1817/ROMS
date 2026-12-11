package com.reservoir.application.service;

import com.reservoir.application.config.TrendProperties;
import com.reservoir.domain.monitor.adapter.repository.IMonitorDataRepository;
import com.reservoir.domain.monitor.model.entity.MonitorDataEntity;
import com.reservoir.domain.monitor.model.valobj.TrendHintVO;
import com.reservoir.domain.monitor.model.valobj.TrendParams;
import com.reservoir.domain.monitor.service.TrendDomainService;
import com.reservoir.domain.reservoir.adapter.repository.IReservoirRepository;
import com.reservoir.domain.reservoir.model.entity.ReservoirEntity;
import com.reservoir.types.exception.BusinessException;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 趋势提示应用服务：负责参数校验、窗口定位与依赖装配，算法本身在 domain。
 *
 * <p>窗口右端取该水库**最新观测时刻**而非墙钟时间：趋势描述的是"最近一段观测的变化"，
 * 若监测中断三个月就用系统当前时间，会得到误导性的 NO_DATA。
 */
@Service
public class TrendAppService {

    private final IReservoirRepository reservoirRepository;
    private final IMonitorDataRepository monitorRepository;
    private final TrendProperties properties;

    public TrendAppService(IReservoirRepository reservoirRepository,
                           IMonitorDataRepository monitorRepository,
                           TrendProperties properties) {
        this.reservoirRepository = reservoirRepository;
        this.monitorRepository = monitorRepository;
        this.properties = properties;
    }

    public TrendHintVO estimate(Long reservoirId, Integer analysisHours, Integer forecastHours) {
        TrendParams defaults = properties.toParams();
        int hours = analysisHours == null ? defaults.analysisHours() : analysisHours;
        int ahead = forecastHours == null ? defaults.forecastHours() : forecastHours;
        if (hours < 1 || hours > 168) {
            throw new BusinessException(400, "analysisHours 必须在 1 到 168 之间");
        }
        if (ahead < 1 || ahead > 6) {
            throw new BusinessException(400, "forecastHours 必须在 1 到 6 之间");
        }
        if (ahead > hours / 4) {
            throw new BusinessException(400, "外推时长不能超过分析窗口的四分之一");
        }

        ReservoirEntity reservoir = reservoirRepository.findById(reservoirId)
                .orElseThrow(() -> new BusinessException(404, "水库不存在"));
        LocalDateTime windowEnd = monitorRepository.findLatestTime(reservoirId)
                .orElse(LocalDateTime.now());
        List<MonitorDataEntity> samples = monitorRepository.findForTrend(
                reservoirId, windowEnd.minusHours(hours), windowEnd, 500);

        TrendParams params = new TrendParams(hours, ahead, defaults.minSamples(),
                defaults.maxGapMinutes(), defaults.tau(), defaults.minRSquared(),
                defaults.slopePositiveOnly());
        return TrendDomainService.estimate(samples, reservoir.getWarningWaterLevel(), params);
    }
}
