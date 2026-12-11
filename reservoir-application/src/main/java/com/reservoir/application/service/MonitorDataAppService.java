package com.reservoir.application.service;

import com.reservoir.api.dto.MonitorDataCreateRequest;
import com.reservoir.api.dto.MonitorDataUpdateRequest;
import com.reservoir.api.dto.VoidRequest;
import com.reservoir.domain.monitor.adapter.repository.IMonitorDataRepository;
import com.reservoir.domain.monitor.model.entity.MonitorDataEntity;
import com.reservoir.domain.monitor.model.valobj.MonitorStatisticsVO;
import com.reservoir.domain.reservoir.adapter.repository.IReservoirRepository;
import com.reservoir.domain.reservoir.model.entity.ReservoirEntity;
import com.reservoir.types.common.PageResult;
import com.reservoir.types.context.LoginUser;
import com.reservoir.types.exception.BusinessException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 监测数据应用服务：负责分页、统计、录入/修改/删除的流程编排与事务边界。
 * 预警重算不在本类实现，委托 {@link WarningAppService}，两者在同一事务内完成。
 */
@Service
public class MonitorDataAppService {

    private final IMonitorDataRepository monitorRepository;
    private final IReservoirRepository reservoirRepository;
    private final WarningAppService warningAppService;

    public MonitorDataAppService(IMonitorDataRepository monitorRepository,
                                 IReservoirRepository reservoirRepository,
                                 WarningAppService warningAppService) {
        this.monitorRepository = monitorRepository;
        this.reservoirRepository = reservoirRepository;
        this.warningAppService = warningAppService;
    }

    public PageResult<MonitorDataEntity> page(Long reservoirId, LocalDateTime startTime,
                                              LocalDateTime endTime, long current, long size) {
        if (startTime != null && endTime != null && startTime.isAfter(endTime)) {
            throw new BusinessException(400, "开始时间不能晚于结束时间");
        }
        if (reservoirId != null) {
            requireReservoir(reservoirId);
        }
        int offset = (int) Math.max(0, (current - 1) * size);
        List<MonitorDataEntity> records = monitorRepository.findPage(
                reservoirId, startTime, endTime, offset, (int) size);
        long total = monitorRepository.countPage(reservoirId, startTime, endTime);
        return new PageResult<>(records, total, current, size);
    }

    public MonitorStatisticsVO statistics(Long reservoirId) {
        requireReservoir(reservoirId);
        return monitorRepository.statistics(reservoirId);
    }

    @Transactional
    public MonitorDataEntity create(MonitorDataCreateRequest request) {
        ReservoirEntity reservoir = requireReservoir(request.reservoirId());
        requireAnyMonitorValue(request.waterLevel(), request.rainfall(), request.storageCapacity());
        MonitorDataEntity data = new MonitorDataEntity(
                request.reservoirId(),
                request.monitorTime() != null ? request.monitorTime() : LocalDateTime.now(),
                request.waterLevel(),
                request.rainfall(),
                request.storageCapacity(),
                isBlank(request.dataSource()) ? "人工录入" : request.dataSource(),
                request.remark());
        MonitorDataEntity saved = monitorRepository.save(data);
        warningAppService.recomputeForMonitorData(saved, reservoir);
        warningAppService.recomputeTrendHint(saved, reservoir);
        return saved;
    }

    @Transactional
    public MonitorDataEntity update(Long id, MonitorDataUpdateRequest request) {
        MonitorDataEntity existing = monitorRepository.findById(id)
                .orElseThrow(() -> new BusinessException(404, "监测数据不存在"));
        if (existing.isVoided()) {
            throw new BusinessException(409, "监测数据已作废，不可修改");
        }
        ReservoirEntity reservoir = requireReservoir(request.reservoirId());
        requireAnyMonitorValue(request.waterLevel(), request.rainfall(), request.storageCapacity());

        existing.setReservoirId(request.reservoirId());
        existing.setMonitorTime(request.monitorTime() != null
                ? request.monitorTime() : existing.getMonitorTime());
        existing.setDataSource(isBlank(request.dataSource())
                ? existing.getDataSource() : request.dataSource());
        existing.setWaterLevel(request.waterLevel());
        existing.setRainfall(request.rainfall());
        existing.setStorageCapacity(request.storageCapacity());
        existing.setRemark(request.remark());

        MonitorDataEntity updated = monitorRepository.save(existing);
        warningAppService.recomputeForMonitorData(updated, reservoir);
        warningAppService.recomputeTrendHint(updated, reservoir);
        return updated;
    }

    @Transactional
    public void delete(Long id) {
        monitorRepository.findById(id)
                .orElseThrow(() -> new BusinessException(404, "监测数据不存在"));
        warningAppService.deleteUnprocessedByMonitorDataId(id);
        monitorRepository.deleteById(id);
    }

    /**
     * 逻辑作废（P1a）：误录数据保留证据、列表与统计不再计入，
     * 同事务删除其生成的未处理预警（已处理预警保留为历史），趋势窗口不再使用该数据。
     */
    @Transactional
    public void voidData(Long id, VoidRequest request, LoginUser operator) {
        MonitorDataEntity data = monitorRepository.findById(id)
                .orElseThrow(() -> new BusinessException(404, "监测数据不存在"));
        data.voidIt(operator.id(), request.reason());
        monitorRepository.save(data);
        warningAppService.deleteUnprocessedByMonitorDataId(id);
    }

    private ReservoirEntity requireReservoir(Long reservoirId) {
        return reservoirRepository.findById(reservoirId)
                .orElseThrow(() -> new BusinessException(404, "水库不存在"));
    }

    private void requireAnyMonitorValue(BigDecimal waterLevel, BigDecimal rainfall,
                                        BigDecimal storageCapacity) {
        if (waterLevel == null && rainfall == null && storageCapacity == null) {
            throw new BusinessException(400, "至少填写一项监测值（水位、雨量或库容）");
        }
    }

    private boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
