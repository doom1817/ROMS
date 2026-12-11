package com.reservoir.domain.inspection.adapter.repository;

import com.reservoir.domain.inspection.model.entity.HazardEntity;
import java.util.Optional;
import java.util.List;

/** HazardEntity 仓储端口，实现由 infrastructure 提供，查询默认排除作废数据。 */
public interface IHazardRepository {
        Optional<HazardEntity> findById(Long id);
    List<HazardEntity> findPage(Long reservoirId, String level, String status, Long viewerId,
                                boolean inspectorScope, Long assigneeId, boolean overdueOnly, int offset, int size);
    long countPage(Long reservoirId, String level, String status, Long viewerId,
                   boolean inspectorScope, Long assigneeId, boolean overdueOnly);
    HazardEntity save(HazardEntity entity);

    /** 复核退回时清空提交时间（updateById 会忽略 null，必须显式置空） */
    void clearSubmitTime(Long id);
    long countUnprocessed();

    /** 作为上报人或处理人关联的隐患数，删除用户前做关联检查 */
    long countByReporterOrHandler(Long userId);
}
