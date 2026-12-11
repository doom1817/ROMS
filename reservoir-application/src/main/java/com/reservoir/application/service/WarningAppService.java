package com.reservoir.application.service;

import com.reservoir.domain.monitor.adapter.repository.IWarningRepository;
import com.reservoir.domain.monitor.model.entity.MonitorDataEntity;
import com.reservoir.domain.monitor.model.entity.WarningEntity;
import com.reservoir.domain.monitor.model.valobj.TrendHintVO;
import com.reservoir.domain.monitor.service.WarningRule;
import com.reservoir.domain.reservoir.model.entity.ReservoirEntity;
import com.reservoir.types.common.PageResult;
import com.reservoir.types.enums.DictEnums;
import com.reservoir.types.exception.BusinessException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 预警应用服务：阈值判警由 {@link WarningRule} 完成，本类只负责
 * "删旧未处理 → 按规则重建 → 落库"的编排与事务。
 * 去重口径：同一监测数据同类型最多一条未处理预警，已处理预警保留为历史。
 */
@Service
public class WarningAppService {

    private final IWarningRepository warningRepository;
    private final TrendAppService trendAppService;

    public WarningAppService(IWarningRepository warningRepository, TrendAppService trendAppService) {
        this.warningRepository = warningRepository;
        this.trendAppService = trendAppService;
    }

    /** 监测数据新增/修改后重算预警：先删该数据未处理预警，再按最新值与阈值重建 */
    public void recomputeForMonitorData(MonitorDataEntity data, ReservoirEntity reservoir) {
        warningRepository.deleteUnprocessedByMonitorDataId(data.getId());
        List<WarningEntity> warnings = WarningRule.evaluate(
                data, reservoir.getWarningWaterLevel(), reservoir.getWarningRainfall());
        for (WarningEntity warning : warnings) {
            warningRepository.save(warning);
        }
    }

    /**
     * 趋势提示落库出口：与实时查询调用同一个估计算法，满足触发条件才写入 warning_record。
     * 去重由仓储保证——同一监测数据同一类型最多一条未处理记录。
     */
    public void recomputeTrendHint(MonitorDataEntity data, ReservoirEntity reservoir) {
        TrendHintVO hint = trendAppService.estimate(reservoir.getId(), null, null);
        if (!hint.estimable() || hint.leadHours() == null) {
            return;
        }
        if (warningRepository.existsUnprocessed(data.getId(), DictEnums.WarningType.TREND)) {
            return;
        }
        long hours = hint.windowStart() == null || hint.windowEnd() == null
                ? 24 : Duration.between(hint.windowStart(), hint.windowEnd()).toHours();
        String fit = "LINEAR_FALLBACK".equals(hint.strategy()) ? "线性拟合（曲率退化）" : "二次拟合";
        String content = String.format(
                "按近 %d 小时变化趋势（+%s m/h，%s），预计约 %d 小时后水位达到 %s m，接近警戒水位 %s m",
                hours, hint.slope(), fit,
                hint.leadHours(), hint.forecastWaterLevel(), hint.warningWaterLevel());
        warningRepository.save(new WarningEntity(
                reservoir.getId(), data.getId(), DictEnums.WarningType.TREND.getCode(),
                hint.forecastWaterLevel(), hint.warningWaterLevel(),
                DictEnums.WarningLevel.HINT.getCode(), content));
    }

    public void deleteUnprocessedByMonitorDataId(Long monitorDataId) {
        warningRepository.deleteUnprocessedByMonitorDataId(monitorDataId);
    }

    public PageResult<WarningEntity> page(Long reservoirId, String processStatus, String warningType,
                                          LocalDateTime startTime, LocalDateTime endTime,
                                          long current, long size) {
        if (startTime != null && endTime != null && startTime.isAfter(endTime)) {
            throw new BusinessException(400, "开始时间不能晚于结束时间");
        }
        int offset = (int) Math.max(0, (current - 1) * size);
        List<WarningEntity> records = warningRepository.findPage(
                reservoirId, processStatus, warningType, startTime, endTime, offset, (int) size);
        long total = warningRepository.countPage(
                reservoirId, processStatus, warningType, startTime, endTime);
        return new PageResult<>(records, total, current, size);
    }

    /** 处置：未处理 → 已处理，重复处理抛 409，由领域实体保证状态不变量 */
    @Transactional
    public void process(Long id, String result, Long handlerId) {
        WarningEntity warning = warningRepository.findById(id)
                .orElseThrow(() -> new BusinessException(404, "预警不存在"));
        warning.process(handlerId, result);
        warningRepository.save(warning);
    }
}
