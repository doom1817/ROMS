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

    /** 与被删用户有关的全部隐患数：上报人/处理人/责任人/复核人，含作废行（外键对作废行仍生效） */
    long countRelatedToUser(Long userId);

    /**
     * 未闭环隐患分页/计数：排除已处理终态与作废记录。
     * 供 AI 问答与看板统一口径使用，避免与 countUnprocessed 的统计结果矛盾。
     */
    List<HazardEntity> findOpenPage(Long reservoirId, Long viewerId, boolean inspectorScope,
                                    int offset, int size);

    long countOpen(Long reservoirId, Long viewerId, boolean inspectorScope);
}
