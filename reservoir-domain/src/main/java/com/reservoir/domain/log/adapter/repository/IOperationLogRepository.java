package com.reservoir.domain.log.adapter.repository;

import com.reservoir.domain.log.model.entity.OperationLogEntity;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 操作日志仓储端口（P3）。
 *
 * <p>只提供"写入"与"按条件分页读"，不提供修改与删除——审计日志一旦落库就不该被业务代码改动。
 */
public interface IOperationLogRepository {

    /** 写入一条日志。调用方须吞掉异常，日志失败不得影响主业务 */
    void save(OperationLogEntity entity);

    /**
     * 分页查询，所有条件均可为 null 表示不限。
     * 结果按 create_time 倒序（同秒内按 id 倒序，保证顺序稳定）。
     */
    List<OperationLogEntity> findPage(String targetType, Long targetId, Long userId,
                                      LocalDateTime startTime, LocalDateTime endTime,
                                      int offset, int size);

    long countPage(String targetType, Long targetId, Long userId,
                   LocalDateTime startTime, LocalDateTime endTime);
}
