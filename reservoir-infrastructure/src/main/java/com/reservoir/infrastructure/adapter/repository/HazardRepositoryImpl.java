package com.reservoir.infrastructure.adapter.repository;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.reservoir.domain.inspection.adapter.repository.IHazardRepository;
import com.reservoir.domain.inspection.model.entity.HazardEntity;
import com.reservoir.infrastructure.dao.mapper.HazardMapper;
import com.reservoir.infrastructure.dao.po.HazardPO;
import com.reservoir.types.enums.DictEnums;
import com.reservoir.types.exception.BusinessException;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

/**
 * 隐患仓储实现。
 * <p>数据范围：inspectorScope = true 时仅返回本人上报的记录。改进方案 P1 增加
 * assignee_id 后，此处需改为 (reporter_id = viewerId OR assignee_id = viewerId)，
 * 否则被分派的任务对责任人不可见，闭环会断。当前表无该列，先保持旧口径。
 */
@Repository
public class HazardRepositoryImpl implements IHazardRepository {

    private final HazardMapper mapper;

    public HazardRepositoryImpl(HazardMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public Optional<HazardEntity> findById(Long id) {
        return Optional.ofNullable(mapper.selectById(id)).map(this::toEntity);
    }

    @Override
    public List<HazardEntity> findPage(Long reservoirId, String level, String status,
                                       Long viewerId, boolean inspectorScope, Long assigneeId,
                                       boolean overdueOnly, int offset, int size) {
        Page<HazardPO> page = new Page<>(offset / Math.max(size, 1) + 1L, size);
        page.setSearchCount(false);
        return mapper.selectPage(page, filterWrapper(reservoirId, level, status, viewerId,
                inspectorScope, assigneeId, overdueOnly))
                .getRecords().stream().map(this::toEntity).toList();
    }

    @Override
    public long countPage(Long reservoirId, String level, String status,
                          Long viewerId, boolean inspectorScope, Long assigneeId, boolean overdueOnly) {
        return mapper.selectCount(filterWrapper(reservoirId, level, status, viewerId,
                inspectorScope, assigneeId, overdueOnly));
    }

    @Override
    public HazardEntity save(HazardEntity entity) {
        HazardPO po = toPO(entity);
        if (po.getId() == null) {
            mapper.insert(po);
        } else if (mapper.updateById(po) == 0) {
            // P1a 乐观锁：@Version 条件未命中即并发修改冲突（复核/处置高并发场景）
            throw new BusinessException(409, "数据已被他人修改，请刷新后重试");
        }
        entity.setId(po.getId());
        return entity;
    }

    @Override
    public void clearSubmitTime(Long id) {
        mapper.update(null, new com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper<HazardPO>()
                .eq(HazardPO::getId, id)
                .set(HazardPO::getSubmitTime, null));
    }

    @Override
    public long countUnprocessed() {
        return mapper.selectCount(new LambdaQueryWrapper<HazardPO>()
                .eq(HazardPO::getVoided, false)
                .ne(HazardPO::getProcessStatus, DictEnums.HazardProcessStatus.PROCESSED.getCode()));
    }

    @Override
    public long countByReporterOrHandler(Long userId) {
        return mapper.selectCount(new LambdaQueryWrapper<HazardPO>()
                .and(q -> q.eq(HazardPO::getReporterId, userId)
                        .or().eq(HazardPO::getHandlerId, userId)));
    }

    @Override
    public long countRelatedToUser(Long userId) {
        // 不加 voided 过滤：外键约束对逻辑作废行依然生效，否则删用户仍会触发 500
        return mapper.selectCount(new LambdaQueryWrapper<HazardPO>()
                .and(q -> q.eq(HazardPO::getReporterId, userId)
                        .or().eq(HazardPO::getHandlerId, userId)
                        .or().eq(HazardPO::getAssigneeId, userId)
                        .or().eq(HazardPO::getRecheckId, userId)));
    }

    @Override
    public List<HazardEntity> findOpenPage(Long reservoirId, Long viewerId, boolean inspectorScope,
                                           int offset, int size) {
        Page<HazardPO> page = new Page<>(offset / Math.max(size, 1) + 1L, size);
        page.setSearchCount(false);
        return mapper.selectPage(page, openWrapper(reservoirId, viewerId, inspectorScope))
                .getRecords().stream().map(this::toEntity).toList();
    }

    @Override
    public long countOpen(Long reservoirId, Long viewerId, boolean inspectorScope) {
        return mapper.selectCount(openWrapper(reservoirId, viewerId, inspectorScope));
    }

    /** 未闭环：排除作废与已处理终态，叠加 INSPECTOR 数据范围 */
    private LambdaQueryWrapper<HazardPO> openWrapper(Long reservoirId, Long viewerId,
                                                     boolean inspectorScope) {
        LambdaQueryWrapper<HazardPO> w = new LambdaQueryWrapper<>();
        w.eq(HazardPO::getVoided, false)
                .ne(HazardPO::getProcessStatus, DictEnums.HazardProcessStatus.PROCESSED.getCode());
        if (reservoirId != null) {
            w.eq(HazardPO::getReservoirId, reservoirId);
        }
        if (inspectorScope && viewerId != null) {
            w.and(q -> q.eq(HazardPO::getReporterId, viewerId)
                    .or().eq(HazardPO::getAssigneeId, viewerId));
        }
        w.orderByDesc(HazardPO::getReportTime);
        return w;
    }

    private LambdaQueryWrapper<HazardPO> filterWrapper(Long reservoirId, String level, String status,
                                                       Long viewerId, boolean inspectorScope,
                                                       Long assigneeId, boolean overdueOnly) {
        LambdaQueryWrapper<HazardPO> w = new LambdaQueryWrapper<>();
        w.eq(HazardPO::getVoided, false);
        if (reservoirId != null) {
            w.eq(HazardPO::getReservoirId, reservoirId);
        }
        if (level != null && !level.isBlank()) {
            w.eq(HazardPO::getHazardLevel, level);
        }
        if (status != null && !status.isBlank()) {
            w.eq(HazardPO::getProcessStatus, status);
        }
        if (inspectorScope && viewerId != null) {
            // INSPECTOR 数据范围：本人上报 或 指派给本人（改进方案 §6.3，分派链路在查询环节不能断）
            w.and(q -> q.eq(HazardPO::getReporterId, viewerId)
                    .or().eq(HazardPO::getAssigneeId, viewerId));
        }
        if (assigneeId != null) {
            w.eq(HazardPO::getAssigneeId, assigneeId);
        }
        if (overdueOnly) {
            w.lt(HazardPO::getDueDate, java.time.LocalDate.now())
                    .ne(HazardPO::getProcessStatus, "已处理");
        }
        w.orderByDesc(HazardPO::getReportTime);
        return w;
    }

    private HazardEntity toEntity(HazardPO p) {
        HazardEntity e = new HazardEntity();
        e.setId(p.getId());
        e.setReservoirId(p.getReservoirId());
        e.setReporterId(p.getReporterId());
        e.setHazardTitle(p.getHazardTitle());
        e.setHazardContent(p.getHazardContent());
        e.setHazardLevel(p.getHazardLevel());
        e.setLocation(p.getLocation());
        e.setProcessStatus(p.getProcessStatus());
        e.setHandlerId(p.getHandlerId());
        e.setHandleResult(p.getHandleResult());
        e.setReportTime(p.getReportTime());
        e.setHandleTime(p.getHandleTime());
        e.setAssigneeId(p.getAssigneeId());
        e.setAssignTime(p.getAssignTime());
        e.setDueDate(p.getDueDate());
        e.setPriority(p.getPriority());
        e.setSubmitTime(p.getSubmitTime());
        e.setRecheckId(p.getRecheckId());
        e.setRecheckTime(p.getRecheckTime());
        e.setRecheckResult(p.getRecheckResult());
        e.setRecheckPassed(p.getRecheckPassed());
        e.setCloseType(p.getCloseType());
        e.setVersion(p.getVersion() == null ? 0 : p.getVersion());
        e.setVoided(Boolean.TRUE.equals(p.getVoided()));
        e.setVoidReason(p.getVoidReason());
        e.setVoidedBy(p.getVoidedBy());
        e.setVoidTime(p.getVoidTime());
        e.setSourceType(p.getSourceType() == null ? "MANUAL" : p.getSourceType());
        e.setInspectionId(p.getInspectionId());
        return e;
    }

    private HazardPO toPO(HazardEntity e) {
        HazardPO p = new HazardPO();
        p.setId(e.getId());
        p.setReservoirId(e.getReservoirId());
        p.setReporterId(e.getReporterId());
        p.setHazardTitle(e.getHazardTitle());
        p.setHazardContent(e.getHazardContent());
        p.setHazardLevel(e.getHazardLevel());
        p.setLocation(e.getLocation());
        p.setProcessStatus(e.getProcessStatus());
        p.setHandlerId(e.getHandlerId());
        p.setHandleResult(e.getHandleResult());
        p.setReportTime(e.getReportTime());
        p.setHandleTime(e.getHandleTime());
        p.setAssigneeId(e.getAssigneeId());
        p.setAssignTime(e.getAssignTime());
        p.setDueDate(e.getDueDate());
        p.setPriority(e.getPriority());
        p.setSubmitTime(e.getSubmitTime());
        p.setRecheckId(e.getRecheckId());
        p.setRecheckTime(e.getRecheckTime());
        p.setRecheckResult(e.getRecheckResult());
        p.setRecheckPassed(e.getRecheckPassed());
        p.setCloseType(e.getCloseType());
        p.setVersion(e.getVersion());
        p.setVoided(e.isVoided());
        p.setVoidReason(e.getVoidReason());
        p.setVoidedBy(e.getVoidedBy());
        p.setVoidTime(e.getVoidTime());
        p.setSourceType(e.getSourceType() == null ? "MANUAL" : e.getSourceType());
        p.setInspectionId(e.getInspectionId());
        return p;
    }
}
