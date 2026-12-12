package com.reservoir.domain.monitor.adapter.repository;

import com.reservoir.domain.monitor.model.entity.WarningEntity;
import com.reservoir.types.enums.DictEnums;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

/**
 * 预警仓储端口。domain 只声明接口，实现由 infrastructure 提供。
 * 所有查询默认排除 voided = 1 的记录。
 */
public interface IWarningRepository {

    Optional<WarningEntity> findById(Long id);

    /** 同一监测数据 + 同一类型是否已有未处理预警（去重） */
    boolean existsUnprocessed(Long monitorDataId, DictEnums.WarningType type);

    /** 删除某条监测数据生成的未处理预警（重算用） */
    int deleteUnprocessedByMonitorDataId(Long monitorDataId);

    List<WarningEntity> findPage(Long reservoirId, String processStatus, String warningType,
                                 LocalDateTime startTime, LocalDateTime endTime, int offset, int size);

    long countPage(Long reservoirId, String processStatus, String warningType,
                   LocalDateTime startTime, LocalDateTime endTime);

    WarningEntity save(WarningEntity entity);

    long countUnprocessed();

    /** 作为预警处理人关联的预警数，含作废行（外键对作废行仍生效），删除用户前校验 */
    long countByHandlerId(Long userId);

    /** 查找冷却窗口内同水库同类型的最新一条未处理预警（持续越限防刷屏用） */
    Optional<WarningEntity> findLatestUnprocessedSince(Long reservoirId, String warningType, LocalDateTime since);
}
