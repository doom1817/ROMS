package com.reservoir.infrastructure.adapter.repository;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.reservoir.domain.ai.adapter.repository.IAiReportRepository;
import com.reservoir.domain.ai.model.entity.AiReportEntity;
import com.reservoir.infrastructure.dao.mapper.AiReportMapper;
import com.reservoir.infrastructure.dao.po.AiReportPO;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

/**
 * AI 报告仓储实现。报告为长文本，按创建时间倒序分页。
 */
@Repository
public class AiReportRepositoryImpl implements IAiReportRepository {

    private final AiReportMapper mapper;

    public AiReportRepositoryImpl(AiReportMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public Optional<AiReportEntity> findById(Long id) {
        return Optional.ofNullable(mapper.selectById(id)).map(this::toEntity);
    }

    @Override
    public List<AiReportEntity> findPage(Long reservoirId, String reportType, int offset, int size) {
        Page<AiReportPO> page = new Page<>(offset / Math.max(size, 1) + 1L, size);
        page.setSearchCount(false);
        return mapper.selectPage(page, filterWrapper(reservoirId, reportType))
                .getRecords().stream().map(this::toEntity).toList();
    }

    @Override
    public long countPage(Long reservoirId, String reportType) {
        return mapper.selectCount(filterWrapper(reservoirId, reportType));
    }

    @Override
    public AiReportEntity save(AiReportEntity entity) {
        AiReportPO po = toPO(entity);
        if (po.getId() == null) {
            mapper.insert(po);
        } else {
            mapper.updateById(po);
        }
        entity.setId(po.getId());
        return entity;
    }

    @Override
    public long countByGeneratedBy(Long userId) {
        return mapper.selectCount(new LambdaQueryWrapper<AiReportPO>()
                .eq(AiReportPO::getGeneratedBy, userId));
    }

    private LambdaQueryWrapper<AiReportPO> filterWrapper(Long reservoirId, String reportType) {
        LambdaQueryWrapper<AiReportPO> w = new LambdaQueryWrapper<>();
        if (reservoirId != null) {
            w.eq(AiReportPO::getReservoirId, reservoirId);
        }
        if (reportType != null && !reportType.isBlank()) {
            w.eq(AiReportPO::getReportType, reportType);
        }
        w.orderByDesc(AiReportPO::getCreateTime);
        return w;
    }

    private AiReportEntity toEntity(AiReportPO p) {
        AiReportEntity e = new AiReportEntity();
        e.setId(p.getId());
        e.setReservoirId(p.getReservoirId());
        e.setReportTitle(p.getReportTitle());
        e.setReportType(p.getReportType());
        e.setReportContent(p.getReportContent());
        e.setGeneratedBy(p.getGeneratedBy());
        e.setCreateTime(p.getCreateTime());
        e.setVersion(0);
        e.setVoided(false);
        return e;
    }

    private AiReportPO toPO(AiReportEntity e) {
        AiReportPO p = new AiReportPO();
        p.setId(e.getId());
        p.setReservoirId(e.getReservoirId());
        p.setReportTitle(e.getReportTitle());
        p.setReportType(e.getReportType());
        p.setReportContent(e.getReportContent());
        p.setGeneratedBy(e.getGeneratedBy());
        p.setCreateTime(e.getCreateTime());
        return p;
    }
}
