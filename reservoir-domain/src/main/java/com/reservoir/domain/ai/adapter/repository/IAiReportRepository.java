package com.reservoir.domain.ai.adapter.repository;

import com.reservoir.domain.ai.model.entity.AiReportEntity;
import java.util.Optional;
import java.util.List;

/** AiReportEntity 仓储端口，实现由 infrastructure 提供，查询默认排除作废数据。 */
public interface IAiReportRepository {
        Optional<AiReportEntity> findById(Long id);
    List<AiReportEntity> findPage(Long reservoirId, String reportType, int offset, int size);
    long countPage(Long reservoirId, String reportType);
    AiReportEntity save(AiReportEntity entity);

    /** 某人生成的报告数，删除用户前做关联检查 */
    long countByGeneratedBy(Long userId);
}
