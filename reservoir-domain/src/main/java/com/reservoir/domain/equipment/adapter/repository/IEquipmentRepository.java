package com.reservoir.domain.equipment.adapter.repository;

import com.reservoir.domain.equipment.model.entity.EquipmentEntity;
import com.reservoir.domain.equipment.model.entity.MaintenanceEntity;
import java.util.Optional;
import java.util.List;

/** EquipmentEntity 仓储端口，实现由 infrastructure 提供，查询默认排除作废数据。 */
public interface IEquipmentRepository {
        Optional<EquipmentEntity> findById(Long id);
    List<EquipmentEntity> findPage(Long reservoirId, String type, String status, int offset, int size);
    long countPage(Long reservoirId, String type, String status);
    EquipmentEntity save(EquipmentEntity entity);
    void deleteById(Long id);

    // ---- 维修记录（设备子资源） ----
    Optional<MaintenanceEntity> findMaintenanceById(Long id);

    List<MaintenanceEntity> findMaintenancePage(Long equipmentId, int offset, int size);

    long countMaintenances(Long equipmentId);

    MaintenanceEntity saveMaintenance(MaintenanceEntity entity);

    void deleteMaintenanceById(Long id);

    /** 按运行状态分组计数，四态均返回（无记录给 0），供看板汇总 */
    java.util.Map<String, Long> countByStatus();
}
