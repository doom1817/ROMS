package com.reservoir.application.service;

import com.reservoir.domain.monitor.adapter.repository.IWarningRepository;
import com.reservoir.domain.monitor.model.entity.MonitorDataEntity;
import com.reservoir.domain.monitor.model.entity.WarningEntity;
import com.reservoir.domain.monitor.service.WarningRule;
import com.reservoir.domain.reservoir.model.entity.ReservoirEntity;
import com.reservoir.types.common.PageResult;
import com.reservoir.types.exception.BusinessException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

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

    public WarningAppService(IWarningRepository warningRepository) {
        this.warningRepository = warningRepository;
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
