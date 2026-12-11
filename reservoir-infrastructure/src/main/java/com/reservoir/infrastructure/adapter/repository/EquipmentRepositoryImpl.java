package com.reservoir.infrastructure.adapter.repository;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.reservoir.domain.equipment.adapter.repository.IEquipmentRepository;
import com.reservoir.domain.equipment.model.entity.EquipmentEntity;
import com.reservoir.domain.equipment.model.entity.MaintenanceEntity;
import com.reservoir.infrastructure.dao.mapper.EquipmentMapper;
import com.reservoir.infrastructure.dao.mapper.MaintenanceMapper;
import com.reservoir.infrastructure.dao.po.EquipmentPO;
import com.reservoir.infrastructure.dao.po.MaintenancePO;
import com.reservoir.types.enums.DictEnums;
import org.springframework.stereotype.Repository;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 设备仓储实现，含维修记录子资源。
 * 维修记录按 maintenance_time 倒序返回，与旧工程"最近维护在前"的口径一致。
 */
@Repository
public class EquipmentRepositoryImpl implements IEquipmentRepository {

    private final EquipmentMapper equipmentMapper;
    private final MaintenanceMapper maintenanceMapper;

    public EquipmentRepositoryImpl(EquipmentMapper equipmentMapper,
                                   MaintenanceMapper maintenanceMapper) {
        this.equipmentMapper = equipmentMapper;
        this.maintenanceMapper = maintenanceMapper;
    }

    @Override
    public Optional<EquipmentEntity> findById(Long id) {
        return Optional.ofNullable(equipmentMapper.selectById(id)).map(this::toEquipmentEntity);
    }

    @Override
    public List<EquipmentEntity> findPage(Long reservoirId, String type, String status,
                                          int offset, int size) {
        Page<EquipmentPO> page = new Page<>(offset / Math.max(size, 1) + 1L, size);
        page.setSearchCount(false);
        return equipmentMapper.selectPage(page, filterWrapper(reservoirId, type, status))
                .getRecords().stream().map(this::toEquipmentEntity).toList();
    }

    @Override
    public long countPage(Long reservoirId, String type, String status) {
        return equipmentMapper.selectCount(filterWrapper(reservoirId, type, status));
    }

    @Override
    public EquipmentEntity save(EquipmentEntity entity) {
        EquipmentPO po = toEquipmentPO(entity);
        if (po.getId() == null) {
            equipmentMapper.insert(po);
        } else {
            equipmentMapper.updateById(po);
        }
        entity.setId(po.getId());
        return entity;
    }

    @Override
    public void deleteById(Long id) {
        equipmentMapper.deleteById(id);
    }

    @Override
    public Optional<MaintenanceEntity> findMaintenanceById(Long id) {
        return Optional.ofNullable(maintenanceMapper.selectById(id)).map(this::toMaintenanceEntity);
    }

    @Override
    public List<MaintenanceEntity> findMaintenancePage(Long equipmentId, int offset, int size) {
        Page<MaintenancePO> page = new Page<>(offset / Math.max(size, 1) + 1L, size);
        page.setSearchCount(false);
        return maintenanceMapper.selectPage(page, new LambdaQueryWrapper<MaintenancePO>()
                        .eq(MaintenancePO::getEquipmentId, equipmentId)
                        .orderByDesc(MaintenancePO::getMaintenanceTime)
                        .orderByDesc(MaintenancePO::getId))
                .getRecords().stream().map(this::toMaintenanceEntity).toList();
    }

    @Override
    public long countMaintenances(Long equipmentId) {
        return maintenanceMapper.selectCount(new LambdaQueryWrapper<MaintenancePO>()
                .eq(MaintenancePO::getEquipmentId, equipmentId));
    }

    @Override
    public MaintenanceEntity saveMaintenance(MaintenanceEntity entity) {
        MaintenancePO po = toMaintenancePO(entity);
        if (po.getId() == null) {
            maintenanceMapper.insert(po);
        } else {
            maintenanceMapper.updateById(po);
        }
        entity.setId(po.getId());
        return entity;
    }

    @Override
    public void deleteMaintenanceById(Long id) {
        maintenanceMapper.deleteById(id);
    }

    @Override
    public Map<String, Long> countByStatus() {
        Map<String, Long> result = new LinkedHashMap<>();
        for (DictEnums.EquipmentStatus s : DictEnums.EquipmentStatus.values()) {
            result.put(s.getCode(), equipmentMapper.selectCount(
                    new LambdaQueryWrapper<EquipmentPO>().eq(EquipmentPO::getStatus, s.getCode())));
        }
        return result;
    }

    private LambdaQueryWrapper<EquipmentPO> filterWrapper(Long reservoirId, String type, String status) {
        LambdaQueryWrapper<EquipmentPO> w = new LambdaQueryWrapper<>();
        if (reservoirId != null) {
            w.eq(EquipmentPO::getReservoirId, reservoirId);
        }
        if (type != null && !type.isBlank()) {
            w.eq(EquipmentPO::getEquipmentType, type);
        }
        if (status != null && !status.isBlank()) {
            w.eq(EquipmentPO::getStatus, status);
        }
        w.orderByDesc(EquipmentPO::getCreateTime).orderByDesc(EquipmentPO::getId);
        return w;
    }

    private EquipmentEntity toEquipmentEntity(EquipmentPO p) {
        EquipmentEntity e = new EquipmentEntity();
        e.setId(p.getId());
        e.setReservoirId(p.getReservoirId());
        e.setEquipmentName(p.getEquipmentName());
        e.setEquipmentType(p.getEquipmentType());
        e.setLocation(p.getLocation());
        e.setStatus(p.getStatus());
        e.setPurchaseDate(p.getPurchaseDate());
        e.setLastMaintenanceDate(p.getLastMaintenanceDate());
        e.setDescription(p.getDescription());
        e.setCreateTime(p.getCreateTime());
        e.setVersion(0);
        e.setVoided(false);
        return e;
    }

    private EquipmentPO toEquipmentPO(EquipmentEntity e) {
        EquipmentPO p = new EquipmentPO();
        p.setId(e.getId());
        p.setReservoirId(e.getReservoirId());
        p.setEquipmentName(e.getEquipmentName());
        p.setEquipmentType(e.getEquipmentType());
        p.setLocation(e.getLocation());
        p.setStatus(e.getStatus());
        p.setPurchaseDate(e.getPurchaseDate());
        p.setLastMaintenanceDate(e.getLastMaintenanceDate());
        p.setDescription(e.getDescription());
        p.setCreateTime(e.getCreateTime());
        return p;
    }

    private MaintenanceEntity toMaintenanceEntity(MaintenancePO p) {
        MaintenanceEntity e = new MaintenanceEntity();
        e.setId(p.getId());
        e.setEquipmentId(p.getEquipmentId());
        e.setMaintenanceTime(p.getMaintenanceTime());
        e.setMaintenanceContent(p.getMaintenanceContent());
        e.setMaintenancePerson(p.getMaintenancePerson());
        e.setMaintenanceCost(p.getMaintenanceCost());
        e.setRemark(p.getRemark());
        e.setCreateTime(p.getCreateTime());
        e.setVersion(0);
        e.setVoided(false);
        return e;
    }

    private MaintenancePO toMaintenancePO(MaintenanceEntity e) {
        MaintenancePO p = new MaintenancePO();
        p.setId(e.getId());
        p.setEquipmentId(e.getEquipmentId());
        p.setMaintenanceTime(e.getMaintenanceTime());
        p.setMaintenanceContent(e.getMaintenanceContent());
        p.setMaintenancePerson(e.getMaintenancePerson());
        p.setMaintenanceCost(e.getMaintenanceCost());
        p.setRemark(e.getRemark());
        p.setCreateTime(e.getCreateTime());
        return p;
    }
}
