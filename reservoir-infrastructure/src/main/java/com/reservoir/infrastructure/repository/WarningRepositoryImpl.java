package com.reservoir.infrastructure.repository;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.reservoir.domain.monitor.adapter.repository.IWarningRepository;
import com.reservoir.domain.monitor.model.entity.WarningEntity;
import com.reservoir.infrastructure.dao.mapper.WarningMapper;
import com.reservoir.infrastructure.dao.po.WarningPO;
import com.reservoir.types.enums.DictEnums;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

/**
 * 预警仓储实现。
 * 去重口径：同一 monitor_data_id + 同一 warning_type 仅允许一条未处理预警，
 * 修改监测数据时先 deleteUnprocessedByMonitorDataId 再重新判定，已处理预警保留为历史。
 */
@Repository
public class WarningRepositoryImpl implements IWarningRepository {

    private final WarningMapper mapper;

    public WarningRepositoryImpl(WarningMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public Optional<WarningEntity> findById(Long id) {
        return Optional.ofNullable(mapper.selectById(id)).map(this::toEntity);
    }

    @Override
    public boolean existsUnprocessed(Long monitorDataId, DictEnums.WarningType type) {
        if (monitorDataId == null || type == null) {
            return false;
        }
        return mapper.selectCount(new LambdaQueryWrapper<WarningPO>()
                .eq(WarningPO::getMonitorDataId, monitorDataId)
                .eq(WarningPO::getWarningType, type.getCode())
                .eq(WarningPO::getProcessStatus,
                        DictEnums.WarningProcessStatus.UNPROCESSED.getCode())) > 0;
    }

    @Override
    public int deleteUnprocessedByMonitorDataId(Long monitorDataId) {
        return mapper.delete(new LambdaQueryWrapper<WarningPO>()
                .eq(WarningPO::getMonitorDataId, monitorDataId)
                .eq(WarningPO::getProcessStatus,
                        DictEnums.WarningProcessStatus.UNPROCESSED.getCode()));
    }

    @Override
    public List<WarningEntity> findPage(Long reservoirId, String processStatus, String warningType,
                                        LocalDateTime startTime, LocalDateTime endTime,
                                        int offset, int size) {
        Page<WarningPO> page = new Page<>(offset / Math.max(size, 1) + 1L, size);
        page.setSearchCount(false);
        return mapper.selectPage(page, filterWrapper(reservoirId, processStatus, warningType, startTime, endTime))
                .getRecords().stream().map(this::toEntity).toList();
    }

    @Override
    public long countPage(Long reservoirId, String processStatus, String warningType,
                          LocalDateTime startTime, LocalDateTime endTime) {
        return mapper.selectCount(filterWrapper(reservoirId, processStatus, warningType, startTime, endTime));
    }

    @Override
    public WarningEntity save(WarningEntity entity) {
        WarningPO po = toPO(entity);
        if (po.getId() == null) {
            mapper.insert(po);
        } else {
            mapper.updateById(po);
        }
        entity.setId(po.getId());
        return entity;
    }

    @Override
    public long countUnprocessed() {
        return mapper.selectCount(new LambdaQueryWrapper<WarningPO>()
                .eq(WarningPO::getProcessStatus,
                        DictEnums.WarningProcessStatus.UNPROCESSED.getCode()));
    }

    private LambdaQueryWrapper<WarningPO> filterWrapper(Long reservoirId, String processStatus,
                                                        String warningType, LocalDateTime startTime,
                                                        LocalDateTime endTime) {
        LambdaQueryWrapper<WarningPO> w = new LambdaQueryWrapper<>();
        if (reservoirId != null) {
            w.eq(WarningPO::getReservoirId, reservoirId);
        }
        if (processStatus != null && !processStatus.isBlank()) {
            w.eq(WarningPO::getProcessStatus, processStatus);
        }
        if (warningType != null && !warningType.isBlank()) {
            w.eq(WarningPO::getWarningType, warningType);
        }
        if (startTime != null) {
            w.ge(WarningPO::getCreateTime, startTime);
        }
        if (endTime != null) {
            w.le(WarningPO::getCreateTime, endTime);
        }
        w.orderByDesc(WarningPO::getCreateTime);
        return w;
    }

    private WarningEntity toEntity(WarningPO p) {
        WarningEntity e = new WarningEntity();
        e.setId(p.getId());
        e.setReservoirId(p.getReservoirId());
        e.setMonitorDataId(p.getMonitorDataId());
        e.setWarningType(p.getWarningType());
        e.setWarningValue(p.getWarningValue());
        e.setWarningThreshold(p.getWarningThreshold());
        e.setWarningLevel(p.getWarningLevel());
        e.setWarningContent(p.getWarningContent());
        e.setProcessStatus(p.getProcessStatus());
        e.setHandlerId(p.getHandlerId());
        e.setProcessResult(p.getProcessResult());
        e.setCreateTime(p.getCreateTime());
        e.setProcessTime(p.getProcessTime());
        e.setVersion(0);
        e.setVoided(false);
        return e;
    }

    private WarningPO toPO(WarningEntity e) {
        WarningPO p = new WarningPO();
        p.setId(e.getId());
        p.setReservoirId(e.getReservoirId());
        p.setMonitorDataId(e.getMonitorDataId());
        p.setWarningType(e.getWarningType());
        p.setWarningValue(e.getWarningValue());
        p.setWarningThreshold(e.getWarningThreshold());
        p.setWarningLevel(e.getWarningLevel());
        p.setWarningContent(e.getWarningContent());
        p.setProcessStatus(e.getProcessStatus());
        p.setHandlerId(e.getHandlerId());
        p.setProcessResult(e.getProcessResult());
        p.setCreateTime(e.getCreateTime());
        p.setProcessTime(e.getProcessTime());
        return p;
    }
}
