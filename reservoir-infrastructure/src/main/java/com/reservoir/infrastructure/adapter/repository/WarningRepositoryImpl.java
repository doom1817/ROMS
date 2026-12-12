package com.reservoir.infrastructure.adapter.repository;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.reservoir.domain.monitor.adapter.repository.IWarningRepository;
import com.reservoir.domain.monitor.model.entity.WarningEntity;
import com.reservoir.infrastructure.dao.mapper.WarningMapper;
import com.reservoir.infrastructure.dao.po.WarningPO;
import com.reservoir.types.enums.DictEnums;
import com.reservoir.types.exception.BusinessException;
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
                .eq(WarningPO::getVoided, false)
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
        } else if (mapper.updateById(po) == 0) {
            // P1a 乐观锁：@Version 条件未命中即并发修改冲突
            throw new BusinessException(409, "数据已被他人修改，请刷新后重试");
        }
        entity.setId(po.getId());
        return entity;
    }

    @Override
    public long countUnprocessed() {
        return mapper.selectCount(new LambdaQueryWrapper<WarningPO>()
                .eq(WarningPO::getVoided, false)
                .eq(WarningPO::getProcessStatus,
                        DictEnums.WarningProcessStatus.UNPROCESSED.getCode()));
    }

    @Override
    public long countByHandlerId(Long userId) {
        // 不加 voided 过滤：外键对作废行依然生效
        return mapper.selectCount(new LambdaQueryWrapper<WarningPO>()
                .eq(WarningPO::getHandlerId, userId));
    }

    @Override
    public Optional<WarningEntity> findLatestUnprocessedSince(Long reservoirId, String warningType,
                                                              LocalDateTime since) {
        if (reservoirId == null || warningType == null || since == null) {
            return Optional.empty();
        }
        WarningPO po = mapper.selectOne(new LambdaQueryWrapper<WarningPO>()
                .eq(WarningPO::getVoided, false)
                .eq(WarningPO::getReservoirId, reservoirId)
                .eq(WarningPO::getWarningType, warningType)
                .eq(WarningPO::getProcessStatus, DictEnums.WarningProcessStatus.UNPROCESSED.getCode())
                .ge(WarningPO::getCreateTime, since)
                .orderByDesc(WarningPO::getCreateTime)
                .last("LIMIT 1"));
        return Optional.ofNullable(po).map(this::toEntity);
    }

    private LambdaQueryWrapper<WarningPO> filterWrapper(Long reservoirId, String processStatus,
                                                        String warningType, LocalDateTime startTime,
                                                        LocalDateTime endTime) {
        LambdaQueryWrapper<WarningPO> w = new LambdaQueryWrapper<>();
        w.eq(WarningPO::getVoided, false);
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
        e.setVersion(p.getVersion() == null ? 0 : p.getVersion());
        e.setVoided(Boolean.TRUE.equals(p.getVoided()));
        e.setVoidReason(p.getVoidReason());
        e.setVoidedBy(p.getVoidedBy());
        e.setVoidTime(p.getVoidTime());
        e.setHazardId(p.getHazardId());
        e.setProcessDecision(p.getProcessDecision());
        e.setTriggerCount(p.getTriggerCount() == null ? 1 : p.getTriggerCount());
        e.setLastTriggerTime(p.getLastTriggerTime());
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
        p.setVersion(e.getVersion());
        p.setVoided(e.isVoided());
        p.setVoidReason(e.getVoidReason());
        p.setVoidedBy(e.getVoidedBy());
        p.setVoidTime(e.getVoidTime());
        p.setHazardId(e.getHazardId());
        p.setProcessDecision(e.getProcessDecision());
        p.setTriggerCount(e.getTriggerCount() == null ? 1 : e.getTriggerCount());
        p.setLastTriggerTime(e.getLastTriggerTime());
        return p;
    }
}
