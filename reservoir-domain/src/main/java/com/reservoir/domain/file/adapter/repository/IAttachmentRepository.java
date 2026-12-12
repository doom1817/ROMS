package com.reservoir.domain.file.adapter.repository;

import com.reservoir.domain.file.model.entity.AttachmentEntity;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

/** 通用附件仓储端口。 */
public interface IAttachmentRepository {

    Optional<AttachmentEntity> findById(Long id);

    List<AttachmentEntity> findByTarget(String targetType, Long targetId);

    AttachmentEntity save(AttachmentEntity entity);

    void deleteById(Long id);

    /** 物理删除业务记录时同事务清理附件行，返回被删行数 */
    int deleteByTarget(String targetType, Long targetId);

    /** 统计某业务记录已绑定的附件数，用于 6 张上限校验 */
    long countByTarget(String targetType, Long targetId);

    /** 查询早于指定时间仍处于 PENDING 状态的孤儿附件，供定时清理任务回收 */
    List<AttachmentEntity> findStalePending(LocalDateTime before);
}
