package com.reservoir.infrastructure.adapter.repository;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.reservoir.domain.inspection.adapter.repository.IInspectionRepository;
import com.reservoir.domain.inspection.model.entity.InspectionEntity;
import com.reservoir.domain.inspection.model.entity.InspectionItemEntity;
import com.reservoir.infrastructure.dao.mapper.InspectionMapper;
import com.reservoir.infrastructure.dao.po.InspectionPO;
import com.reservoir.types.exception.BusinessException;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

/**
 * 巡检仓储实现。
 * <p>检查项明细（inspection_item）表属于改进方案 P5 阶段，当前数据库尚无该表，
 * findItems 先返回空列表并在接口层保持签名不变，P5 建表后在此补上真实查询。
 */
@Repository
public class InspectionRepositoryImpl implements IInspectionRepository {

    private final InspectionMapper mapper;

    public InspectionRepositoryImpl(InspectionMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public Optional<InspectionEntity> findById(Long id) {
        return Optional.ofNullable(mapper.selectById(id)).map(this::toEntity);
    }

    @Override
    public List<InspectionEntity> findPage(Long reservoirId, Long inspectorId, String status,
                                           LocalDateTime startTime, LocalDateTime endTime,
                                           int offset, int size) {
        Page<InspectionPO> page = new Page<>(offset / Math.max(size, 1) + 1L, size);
        page.setSearchCount(false);
        return mapper.selectPage(page, filterWrapper(reservoirId, inspectorId, status, startTime, endTime))
                .getRecords().stream().map(this::toEntity).toList();
    }

    @Override
    public long countPage(Long reservoirId, Long inspectorId, String status,
                          LocalDateTime startTime, LocalDateTime endTime) {
        return mapper.selectCount(filterWrapper(reservoirId, inspectorId, status, startTime, endTime));
    }

    @Override
    public List<InspectionItemEntity> findItems(Long inspectionId) {
        // P5 阶段建 inspection_item 表后实现；当前返回空列表，不影响主记录展示
        return List.of();
    }

    @Override
    public InspectionEntity save(InspectionEntity entity) {
        InspectionPO po = toPO(entity);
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
    public void deleteById(Long id) {
        mapper.deleteById(id);
    }

    @Override
    public long countByInspectorId(Long inspectorId) {
        return mapper.selectCount(new LambdaQueryWrapper<InspectionPO>()
                .eq(InspectionPO::getInspectorId, inspectorId));
    }

    private LambdaQueryWrapper<InspectionPO> filterWrapper(Long reservoirId, Long inspectorId, String status,
                                                           LocalDateTime startTime, LocalDateTime endTime) {
        LambdaQueryWrapper<InspectionPO> w = new LambdaQueryWrapper<>();
        w.eq(InspectionPO::getVoided, false);
        if (reservoirId != null) {
            w.eq(InspectionPO::getReservoirId, reservoirId);
        }
        if (inspectorId != null) {
            w.eq(InspectionPO::getInspectorId, inspectorId);
        }
        if (status != null && !status.isBlank()) {
            w.eq(InspectionPO::getStatus, status);
        }
        if (startTime != null) {
            w.ge(InspectionPO::getInspectionTime, startTime);
        }
        if (endTime != null) {
            w.le(InspectionPO::getInspectionTime, endTime);
        }
        w.orderByDesc(InspectionPO::getInspectionTime);
        return w;
    }

    private InspectionEntity toEntity(InspectionPO p) {
        InspectionEntity e = new InspectionEntity();
        e.setId(p.getId());
        e.setReservoirId(p.getReservoirId());
        e.setInspectorId(p.getInspectorId());
        e.setInspectionTime(p.getInspectionTime());
        e.setInspectionContent(p.getInspectionContent());
        e.setInspectionResult(p.getInspectionResult());
        e.setStatus(p.getStatus());
        e.setAttachmentUrl(p.getAttachmentUrl());
        e.setCreateTime(p.getCreateTime());
        e.setVersion(p.getVersion() == null ? 0 : p.getVersion());
        e.setVoided(Boolean.TRUE.equals(p.getVoided()));
        return e;
    }

    private InspectionPO toPO(InspectionEntity e) {
        InspectionPO p = new InspectionPO();
        p.setId(e.getId());
        p.setReservoirId(e.getReservoirId());
        p.setInspectorId(e.getInspectorId());
        p.setInspectionTime(e.getInspectionTime());
        p.setInspectionContent(e.getInspectionContent());
        p.setInspectionResult(e.getInspectionResult());
        p.setStatus(e.getStatus());
        p.setAttachmentUrl(e.getAttachmentUrl());
        p.setCreateTime(e.getCreateTime());
        p.setVersion(e.getVersion());
        p.setVoided(e.isVoided());
        p.setVoidReason(e.getVoidReason());
        p.setVoidedBy(e.getVoidedBy());
        p.setVoidTime(e.getVoidTime());
        return p;
    }
}
