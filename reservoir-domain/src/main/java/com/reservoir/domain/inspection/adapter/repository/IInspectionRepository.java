package com.reservoir.domain.inspection.adapter.repository;

import com.reservoir.domain.inspection.model.entity.InspectionEntity;
import com.reservoir.domain.inspection.model.entity.InspectionItemEntity;
import java.util.Optional;
import java.util.List;

/** InspectionEntity 仓储端口，实现由 infrastructure 提供，查询默认排除作废数据。 */
public interface IInspectionRepository {
        Optional<InspectionEntity> findById(Long id);
    List<InspectionEntity> findPage(Long reservoirId, Long inspectorId, String status, java.time.LocalDateTime startTime, java.time.LocalDateTime endTime, int offset, int size);
    long countPage(Long reservoirId, Long inspectorId, String status, java.time.LocalDateTime startTime, java.time.LocalDateTime endTime);
    List<InspectionItemEntity> findItems(Long inspectionId);

    /** 检查项只随主记录整体替换：先删后插，不做逐条更新 */
    void replaceItems(Long inspectionId, List<InspectionItemEntity> items);

    /** 删除主记录时一并清理检查项，避免留下孤儿行 */
    void deleteItems(Long inspectionId);

    InspectionEntity save(InspectionEntity entity);
    void deleteById(Long id);

    /** 某巡检人提交的记录数，删除用户前做关联检查 */
    long countByInspectorId(Long inspectorId);

    /** 按水库与工程分区（inspection_item.item_type）一次查询近期有效巡检，避免 N+1 */
    List<InspectionEntity> findRecentByReservoirAndItemType(Long reservoirId, String itemType,
                                                            Long inspectorId, int limit);

    /** 批量按巡检 ID 集合与可选分区类型读取检查项明细 */
    List<InspectionItemEntity> findItemsByInspectionIds(List<Long> inspectionIds, String itemType);
}
