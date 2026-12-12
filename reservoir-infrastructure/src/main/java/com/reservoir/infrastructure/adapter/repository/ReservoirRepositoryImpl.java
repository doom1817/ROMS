package com.reservoir.infrastructure.adapter.repository;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.reservoir.domain.reservoir.adapter.repository.IReservoirRepository;
import com.reservoir.domain.reservoir.model.entity.ReservoirEntity;
import com.reservoir.infrastructure.dao.mapper.AiReportMapper;
import com.reservoir.infrastructure.dao.mapper.EquipmentMapper;
import com.reservoir.infrastructure.dao.mapper.HazardMapper;
import com.reservoir.infrastructure.dao.mapper.InspectionMapper;
import com.reservoir.infrastructure.dao.mapper.MonitorDataMapper;
import com.reservoir.infrastructure.dao.mapper.ReservoirMapper;
import com.reservoir.infrastructure.dao.mapper.WarningMapper;
import com.reservoir.infrastructure.dao.po.AiReportPO;
import com.reservoir.infrastructure.dao.po.EquipmentPO;
import com.reservoir.infrastructure.dao.po.HazardPO;
import com.reservoir.infrastructure.dao.po.InspectionPO;
import com.reservoir.infrastructure.dao.po.MonitorDataPO;
import com.reservoir.infrastructure.dao.po.ReservoirPO;
import com.reservoir.infrastructure.dao.po.WarningPO;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

/**
 * 水库档案仓储实现。hasAnyReference 覆盖监测、设备、巡检、隐患、预警、AI 报告六类关联，
 * 存在任一关联即返回 true，由应用服务据此拒绝删除（不级联删除，避免产生数据孤儿）。
 */
@Repository
public class ReservoirRepositoryImpl implements IReservoirRepository {

    private final ReservoirMapper reservoirMapper;
    private final MonitorDataMapper monitorDataMapper;
    private final EquipmentMapper equipmentMapper;
    private final InspectionMapper inspectionMapper;
    private final HazardMapper hazardMapper;
    private final WarningMapper warningMapper;
    private final AiReportMapper aiReportMapper;

    public ReservoirRepositoryImpl(ReservoirMapper reservoirMapper,
                                   MonitorDataMapper monitorDataMapper,
                                   EquipmentMapper equipmentMapper,
                                   InspectionMapper inspectionMapper,
                                   HazardMapper hazardMapper,
                                   WarningMapper warningMapper,
                                   AiReportMapper aiReportMapper) {
        this.reservoirMapper = reservoirMapper;
        this.monitorDataMapper = monitorDataMapper;
        this.equipmentMapper = equipmentMapper;
        this.inspectionMapper = inspectionMapper;
        this.hazardMapper = hazardMapper;
        this.warningMapper = warningMapper;
        this.aiReportMapper = aiReportMapper;
    }

    @Override
    public Optional<ReservoirEntity> findById(Long id) {
        return Optional.ofNullable(reservoirMapper.selectById(id)).map(this::toEntity);
    }

    @Override
    public List<ReservoirEntity> findAll() {
        return reservoirMapper.selectList(new LambdaQueryWrapper<ReservoirPO>()
                        .orderByAsc(ReservoirPO::getId))
                .stream().map(this::toEntity).toList();
    }

    @Override
    public long countAll() {
        return reservoirMapper.selectCount(null);
    }

    @Override
    public List<ReservoirEntity> findPage(String keyword, int offset, int size) {
        Page<ReservoirPO> page = new Page<>(offset / Math.max(size, 1) + 1L, size);
        page.setSearchCount(false);
        return reservoirMapper.selectPage(page, keywordWrapper(keyword))
                .getRecords().stream().map(this::toEntity).toList();
    }

    @Override
    public long countPage(String keyword) {
        return reservoirMapper.selectCount(keywordWrapper(keyword));
    }

    @Override
    public ReservoirEntity save(ReservoirEntity entity) {
        ReservoirPO po = toPO(entity);
        if (po.getId() == null) {
            reservoirMapper.insert(po);
        } else {
            reservoirMapper.updateById(po);
        }
        entity.setId(po.getId());
        return entity;
    }

    @Override
    public void deleteById(Long id) {
        reservoirMapper.deleteById(id);
    }

    @Override
    public boolean hasAnyReference(Long reservoirId) {
        return monitorDataMapper.selectCount(new LambdaQueryWrapper<MonitorDataPO>()
                        .eq(MonitorDataPO::getReservoirId, reservoirId)) > 0
                || equipmentMapper.selectCount(new LambdaQueryWrapper<EquipmentPO>()
                        .eq(EquipmentPO::getReservoirId, reservoirId)) > 0
                || inspectionMapper.selectCount(new LambdaQueryWrapper<InspectionPO>()
                        .eq(InspectionPO::getReservoirId, reservoirId)) > 0
                || hazardMapper.selectCount(new LambdaQueryWrapper<HazardPO>()
                        .eq(HazardPO::getReservoirId, reservoirId)) > 0
                || warningMapper.selectCount(new LambdaQueryWrapper<WarningPO>()
                        .eq(WarningPO::getReservoirId, reservoirId)) > 0
                || aiReportMapper.selectCount(new LambdaQueryWrapper<AiReportPO>()
                        .eq(AiReportPO::getReservoirId, reservoirId)) > 0;
    }

    @Override
    public Optional<ReservoirEntity> findByReservoirName(String reservoirName) {
        if (reservoirName == null || reservoirName.isBlank()) {
            return Optional.empty();
        }
        return Optional.ofNullable(reservoirMapper.selectOne(new LambdaQueryWrapper<ReservoirPO>()
                        .eq(ReservoirPO::getReservoirName, reservoirName.trim())
                        .last("LIMIT 1")))
                .map(this::toEntity);
    }

    private LambdaQueryWrapper<ReservoirPO> keywordWrapper(String keyword) {
        LambdaQueryWrapper<ReservoirPO> w = new LambdaQueryWrapper<>();
        // 只按水库名称模糊搜索
        if (keyword != null && !keyword.isBlank()) {
            w.like(ReservoirPO::getReservoirName, keyword);
        }
        w.orderByDesc(ReservoirPO::getId);
        return w;
    }

    private ReservoirEntity toEntity(ReservoirPO p) {
        ReservoirEntity e = new ReservoirEntity();
        e.setId(p.getId());
        e.setReservoirName(p.getReservoirName());
        e.setLocation(p.getLocation());
        e.setManagementUnit(p.getManagementUnit());
        e.setDesignedCapacity(p.getDesignedCapacity());
        e.setNormalWaterLevel(p.getNormalWaterLevel());
        e.setWarningWaterLevel(p.getWarningWaterLevel());
        e.setGuaranteeWaterLevel(p.getGuaranteeWaterLevel());
        e.setWarningRainfall(p.getWarningRainfall());
        e.setDescription(p.getDescription());
        e.setCreateTime(p.getCreateTime());
        e.setUpdateTime(p.getUpdateTime());
        e.setVersion(0);
        e.setVoided(false);
        return e;
    }

    private ReservoirPO toPO(ReservoirEntity e) {
        ReservoirPO p = new ReservoirPO();
        p.setId(e.getId());
        p.setReservoirName(e.getReservoirName());
        p.setLocation(e.getLocation());
        p.setManagementUnit(e.getManagementUnit());
        p.setDesignedCapacity(e.getDesignedCapacity());
        p.setNormalWaterLevel(e.getNormalWaterLevel());
        p.setWarningWaterLevel(e.getWarningWaterLevel());
        p.setGuaranteeWaterLevel(e.getGuaranteeWaterLevel());
        p.setWarningRainfall(e.getWarningRainfall());
        p.setDescription(e.getDescription());
        p.setCreateTime(e.getCreateTime());
        p.setUpdateTime(e.getUpdateTime());
        return p;
    }
}
