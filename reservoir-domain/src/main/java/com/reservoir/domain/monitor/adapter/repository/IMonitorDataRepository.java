package com.reservoir.domain.monitor.adapter.repository;

import com.reservoir.domain.monitor.model.valobj.MonitorStatisticsVO;
import com.reservoir.domain.monitor.model.entity.MonitorDataEntity;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

/**
 * 监测数据仓储端口。domain 只声明接口，实现由 infrastructure 提供。
 * 所有查询默认排除 voided = 1 的记录。
 */
public interface IMonitorDataRepository {

    Optional<MonitorDataEntity> findById(Long id);

    /** 分页查询，条件为空则不过滤 */
    List<MonitorDataEntity> findPage(Long reservoirId, LocalDateTime startTime,
                                     LocalDateTime endTime, int offset, int size);

    long countPage(Long reservoirId, LocalDateTime startTime, LocalDateTime endTime);

    /** 趋势拟合用的时序序列，按时间升序，强制排除作废数据 */
    List<MonitorDataEntity> findForTrend(Long reservoirId, LocalDateTime startTime,
                                         LocalDateTime endTime, int maxPoints);

    MonitorDataEntity save(MonitorDataEntity entity);

    void deleteById(Long id);

    /** 全部监测数据条数（看板总览用） */
    long countAll();

    /** 单库统计：条数、最高水位、平均雨量 */
    MonitorStatisticsVO statistics(Long reservoirId);

    /** 趋势统计用：按监测时间升序返回全部字段（含只有雨量的记录），limit 用于超限判定 */
    List<MonitorDataEntity> findTrend(Long reservoirId, LocalDateTime startTime,
                                      LocalDateTime endTime, int limit);

    /** 全时段趋势用：取该水库最新的 limit 条有效记录，按监测时间升序返回 */
    List<MonitorDataEntity> findLatestTrend(Long reservoirId, int limit);

    /** 该水库最新监测时刻；无数据时为空。趋势窗口以它为右端，而非墙钟时间 */
    Optional<LocalDateTime> findLatestTime(Long reservoirId);

    /** 判重：同一水库同一时刻且未作废 */
    boolean existsByReservoirAndTime(Long reservoirId, LocalDateTime monitorTime);

    /**
     * 导出用：按筛选条件取前 limit 行（按监测时间倒序）。
     * 调用方传 limit = 上限 + 1，据此判断是否超限，避免多打一次 count。
     */
    List<MonitorDataEntity> findForExport(Long reservoirId, LocalDateTime startTime,
                                         LocalDateTime endTime, int limit);
}
