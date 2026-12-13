package com.reservoir.infrastructure.adapter.repository;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.reservoir.domain.inspection.adapter.repository.IInspectionRepository;
import com.reservoir.domain.inspection.model.entity.InspectionEntity;
import com.reservoir.domain.inspection.model.entity.InspectionItemEntity;
import com.reservoir.infrastructure.dao.mapper.InspectionItemMapper;
import com.reservoir.infrastructure.dao.mapper.InspectionMapper;
import com.reservoir.infrastructure.dao.po.InspectionItemPO;
import com.reservoir.infrastructure.dao.po.InspectionPO;
import com.reservoir.types.exception.BusinessException;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

/**
 * 巡检仓储实现。
 * <p>检查项明细（inspection_item）只跟随主记录整体替换：保存主记录后先按 inspection_id
 * 物理删除旧行再批量插入新行，不维护单条检查项的生命周期，也不做逻辑删除。</p>
 */
@Repository
public class InspectionRepositoryImpl implements IInspectionRepository {

    /** 主记录表 */
    private final InspectionMapper mapper;

    /** 检查项明细表 */
    private final InspectionItemMapper itemMapper;

    public InspectionRepositoryImpl(InspectionMapper mapper, InspectionItemMapper itemMapper) {
        this.mapper = mapper;
        this.itemMapper = itemMapper;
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
        if (inspectionId == null) {
            return List.of();
        }
        return itemMapper.selectList(new LambdaQueryWrapper<InspectionItemPO>()
                .eq(InspectionItemPO::getInspectionId, inspectionId)
                .orderByAsc(InspectionItemPO::getId))
                .stream().map(this::toItemEntity).toList();
    }

    @Override
    public void replaceItems(Long inspectionId, List<InspectionItemEntity> items) {
        deleteItems(inspectionId);
        if (items == null || items.isEmpty()) {
            return;
        }
        for (InspectionItemEntity item : items) {
            itemMapper.insert(toItemPO(inspectionId, item));
        }
    }

    @Override
    public void deleteItems(Long inspectionId) {
        if (inspectionId == null) {
            return;
        }
        itemMapper.delete(new LambdaQueryWrapper<InspectionItemPO>()
                .eq(InspectionItemPO::getInspectionId, inspectionId));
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

    @Override
    public List<InspectionEntity> findRecentByReservoirAndItemType(Long reservoirId, String itemType,
                                                                   Long inspectorId, int limit) {
        if (reservoirId == null || itemType == null || itemType.isBlank()) {
            return List.of();
        }
        return mapper.selectRecentByReservoirAndItemType(
                        reservoirId, itemType, inspectorId, Math.max(1, limit))
                .stream().map(this::toEntity).toList();
    }

    @Override
    public List<InspectionItemEntity> findItemsByInspectionIds(List<Long> inspectionIds, String itemType) {
        if (inspectionIds == null || inspectionIds.isEmpty()) {
            return List.of();
        }
        LambdaQueryWrapper<InspectionItemPO> w = new LambdaQueryWrapper<InspectionItemPO>()
                .in(InspectionItemPO::getInspectionId, inspectionIds)
                .orderByAsc(InspectionItemPO::getId);
        if (itemType != null && !itemType.isBlank()) {
            w.eq(InspectionItemPO::getItemType, itemType);
        }
        return itemMapper.selectList(w).stream().map(this::toItemEntity).toList();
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

    private InspectionItemEntity toItemEntity(InspectionItemPO p) {
        InspectionItemEntity e = new InspectionItemEntity();
        e.setId(p.getId());
        e.setInspectionId(p.getInspectionId());
        e.setItemType(p.getItemType());
        e.setResult(p.getResult());
        e.setLocation(p.getLocation());
        e.setDescription(p.getDescription());
        return e;
    }

    private InspectionItemPO toItemPO(Long inspectionId, InspectionItemEntity e) {
        InspectionItemPO p = new InspectionItemPO();
        // 检查项自增主键一律由数据库生成，插入时忽略传入的 id
        p.setInspectionId(inspectionId);
        p.setItemType(e.getItemType());
        p.setResult(e.getResult());
        p.setLocation(e.getLocation());
        p.setDescription(e.getDescription());
        return p;
    }
}
