package com.reservoir.infrastructure.repository;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.reservoir.domain.monitor.adapter.repository.IMonitorDataRepository;
import com.reservoir.domain.monitor.model.entity.MonitorDataEntity;
import com.reservoir.domain.monitor.model.valobj.MonitorStatisticsVO;
import com.reservoir.infrastructure.dao.mapper.MonitorDataMapper;
import com.reservoir.infrastructure.dao.po.MonitorDataPO;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 监测数据仓储实现。
 * <p>注意：当前 monitor_data 表尚无 voided 列，因此查询未附加 voided = 0 条件；
 * P1a 补列后需在此统一加上，否则趋势序列会被已作废的异常值污染。
 */
@Repository
public class MonitorDataRepositoryImpl implements IMonitorDataRepository {

    private final MonitorDataMapper mapper;

    public MonitorDataRepositoryImpl(MonitorDataMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public Optional<MonitorDataEntity> findById(Long id) {
        return Optional.ofNullable(mapper.selectById(id)).map(this::toEntity);
    }

    @Override
    public List<MonitorDataEntity> findPage(Long reservoirId, LocalDateTime startTime,
                                            LocalDateTime endTime, int offset, int size) {
        Page<MonitorDataPO> page = new Page<>(offset / Math.max(size, 1) + 1L, size);
        page.setSearchCount(false);
        return mapper.selectPage(page, timeScopeWrapper(reservoirId, startTime, endTime))
                .getRecords().stream().map(this::toEntity).toList();
    }

    @Override
    public long countPage(Long reservoirId, LocalDateTime startTime, LocalDateTime endTime) {
        return mapper.selectCount(timeScopeWrapper(reservoirId, startTime, endTime));
    }

    @Override
    public List<MonitorDataEntity> findForTrend(Long reservoirId, LocalDateTime startTime,
                                                LocalDateTime endTime, int maxPoints) {
        LambdaQueryWrapper<MonitorDataPO> w = timeScopeWrapper(reservoirId, startTime, endTime)
                .isNotNull(MonitorDataPO::getWaterLevel)
                .orderByAsc(MonitorDataPO::getMonitorTime)
                .last("LIMIT " + Math.max(maxPoints, 1));
        return mapper.selectList(w).stream().map(this::toEntity).toList();
    }

    @Override
    public MonitorDataEntity save(MonitorDataEntity entity) {
        MonitorDataPO po = toPO(entity);
        if (po.getId() == null) {
            mapper.insert(po);
        } else {
            // 监测数据修改是整表单覆盖，连 null 也要写回库（例如清空备注），
            // 因此使用显式 set 而非 updateById（后者默认忽略 null 字段）。
            mapper.update(null, new LambdaUpdateWrapper<MonitorDataPO>()
                    .eq(MonitorDataPO::getId, po.getId())
                    .set(MonitorDataPO::getReservoirId, po.getReservoirId())
                    .set(MonitorDataPO::getMonitorTime, po.getMonitorTime())
                    .set(MonitorDataPO::getWaterLevel, po.getWaterLevel())
                    .set(MonitorDataPO::getRainfall, po.getRainfall())
                    .set(MonitorDataPO::getStorageCapacity, po.getStorageCapacity())
                    .set(MonitorDataPO::getDataSource, po.getDataSource())
                    .set(MonitorDataPO::getRemark, po.getRemark()));
        }
        entity.setId(po.getId());
        return entity;
    }

    @Override
    public void deleteById(Long id) {
        mapper.deleteById(id);
    }

    @Override
    public long countAll() {
        return mapper.selectCount(null);
    }

    @Override
    public MonitorStatisticsVO statistics(Long reservoirId) {
        Map<String, Object> row = mapper.statistics(reservoirId);
        long dataCount = row == null ? 0L
                : ((Number) row.getOrDefault("dataCount", 0L)).longValue();
        BigDecimal maxWaterLevel = toDecimal(row == null ? null : row.get("maxWaterLevel"));
        BigDecimal averageRainfall = toDecimal(row == null ? null : row.get("averageRainfall"))
                .setScale(2, RoundingMode.HALF_UP);
        return new MonitorStatisticsVO(dataCount, maxWaterLevel, averageRainfall);
    }

    @Override
    public List<MonitorDataEntity> findTrend(Long reservoirId, LocalDateTime startTime,
                                             LocalDateTime endTime, int limit) {
        LambdaQueryWrapper<MonitorDataPO> w = new LambdaQueryWrapper<MonitorDataPO>()
                .eq(MonitorDataPO::getReservoirId, reservoirId)
                .ge(MonitorDataPO::getMonitorTime, startTime)
                .le(MonitorDataPO::getMonitorTime, endTime)
                .orderByAsc(MonitorDataPO::getMonitorTime)
                .orderByAsc(MonitorDataPO::getId)
                .last("LIMIT " + Math.max(limit, 1));
        return mapper.selectList(w).stream().map(this::toEntity).toList();
    }

    private BigDecimal toDecimal(Object value) {
        if (value == null) {
            return BigDecimal.ZERO;
        }
        return value instanceof BigDecimal decimal ? decimal : new BigDecimal(value.toString());
    }

    @Override
    public Optional<LocalDateTime> findLatestTime(Long reservoirId) {
        MonitorDataPO latest = mapper.selectOne(new LambdaQueryWrapper<MonitorDataPO>()
                .select(MonitorDataPO::getMonitorTime)
                .eq(MonitorDataPO::getReservoirId, reservoirId)
                .orderByDesc(MonitorDataPO::getMonitorTime)
                .last("LIMIT 1"));
        return latest == null ? Optional.empty() : Optional.ofNullable(latest.getMonitorTime());
    }

    @Override
    public boolean existsByReservoirAndTime(Long reservoirId, LocalDateTime monitorTime) {
        return mapper.selectCount(new LambdaQueryWrapper<MonitorDataPO>()
                .eq(MonitorDataPO::getReservoirId, reservoirId)
                .eq(MonitorDataPO::getMonitorTime, monitorTime)) > 0;
    }

    private LambdaQueryWrapper<MonitorDataPO> timeScopeWrapper(Long reservoirId,
                                                               LocalDateTime startTime,
                                                               LocalDateTime endTime) {
        LambdaQueryWrapper<MonitorDataPO> w = new LambdaQueryWrapper<>();
        if (reservoirId != null) {
            w.eq(MonitorDataPO::getReservoirId, reservoirId);
        }
        if (startTime != null) {
            w.ge(MonitorDataPO::getMonitorTime, startTime);
        }
        if (endTime != null) {
            w.le(MonitorDataPO::getMonitorTime, endTime);
        }
        w.orderByDesc(MonitorDataPO::getMonitorTime).orderByDesc(MonitorDataPO::getId);
        return w;
    }

    private MonitorDataEntity toEntity(MonitorDataPO p) {
        MonitorDataEntity e = new MonitorDataEntity();
        e.setId(p.getId());
        e.setReservoirId(p.getReservoirId());
        e.setMonitorTime(p.getMonitorTime());
        e.setWaterLevel(p.getWaterLevel());
        e.setRainfall(p.getRainfall());
        e.setStorageCapacity(p.getStorageCapacity());
        e.setDataSource(p.getDataSource());
        e.setRemark(p.getRemark());
        e.setCreateTime(p.getCreateTime());
        e.setVersion(0);
        e.setVoided(false);
        return e;
    }

    private MonitorDataPO toPO(MonitorDataEntity e) {
        MonitorDataPO p = new MonitorDataPO();
        p.setId(e.getId());
        p.setReservoirId(e.getReservoirId());
        p.setMonitorTime(e.getMonitorTime());
        p.setWaterLevel(e.getWaterLevel());
        p.setRainfall(e.getRainfall());
        p.setStorageCapacity(e.getStorageCapacity());
        p.setDataSource(e.getDataSource());
        p.setRemark(e.getRemark());
        p.setCreateTime(e.getCreateTime());
        return p;
    }
}
