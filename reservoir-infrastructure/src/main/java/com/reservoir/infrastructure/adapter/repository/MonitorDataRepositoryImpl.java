package com.reservoir.infrastructure.adapter.repository;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.reservoir.domain.monitor.adapter.repository.IMonitorDataRepository;
import com.reservoir.domain.monitor.model.entity.MonitorDataEntity;
import com.reservoir.domain.monitor.model.valobj.MonitorStatisticsVO;
import com.reservoir.infrastructure.dao.mapper.MonitorDataMapper;
import com.reservoir.infrastructure.dao.po.MonitorDataPO;
import com.reservoir.types.exception.BusinessException;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 监测数据仓储实现。
 * <p>P1a 起所有列表/统计/趋势查询统一排除 voided = 1；findById 保留作废记录用于详情追溯；
 * save 更新路径手动携带 version 条件（整表覆盖需要显式 set null，不能走 updateById），
 * 版本冲突返回 409。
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
        // 按时间倒序取窗口内最新的 maxPoints 条有效水位数据（领域层再按时间升序拟合）
        LambdaQueryWrapper<MonitorDataPO> w = new LambdaQueryWrapper<MonitorDataPO>()
                .eq(MonitorDataPO::getVoided, false)
                .eq(MonitorDataPO::getReservoirId, reservoirId)
                .ge(startTime != null, MonitorDataPO::getMonitorTime, startTime)
                .le(endTime != null, MonitorDataPO::getMonitorTime, endTime)
                .isNotNull(MonitorDataPO::getWaterLevel)
                .orderByDesc(MonitorDataPO::getMonitorTime)
                .orderByDesc(MonitorDataPO::getId)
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
            // 乐观锁：以读取时版本为条件，版本推进失败即并发冲突（P1a）。
            Integer expected = po.getVersion() == null ? 0 : po.getVersion();
            int updatedRows = mapper.update(null, new LambdaUpdateWrapper<MonitorDataPO>()
                    .eq(MonitorDataPO::getId, po.getId())
                    .eq(MonitorDataPO::getVersion, expected)
                    .set(MonitorDataPO::getReservoirId, po.getReservoirId())
                    .set(MonitorDataPO::getMonitorTime, po.getMonitorTime())
                    .set(MonitorDataPO::getWaterLevel, po.getWaterLevel())
                    .set(MonitorDataPO::getRainfall, po.getRainfall())
                    .set(MonitorDataPO::getStorageCapacity, po.getStorageCapacity())
                    .set(MonitorDataPO::getDataSource, po.getDataSource())
                    .set(MonitorDataPO::getRemark, po.getRemark())
                    .set(MonitorDataPO::getVersion, expected + 1)
                    .set(MonitorDataPO::getVoided, po.getVoided())
                    .set(MonitorDataPO::getVoidReason, po.getVoidReason())
                    .set(MonitorDataPO::getVoidedBy, po.getVoidedBy())
                    .set(MonitorDataPO::getVoidTime, po.getVoidTime()));
            if (updatedRows == 0) {
                throw new BusinessException(409, "数据已被他人修改，请刷新后重试");
            }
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
        return mapper.selectCount(new LambdaQueryWrapper<MonitorDataPO>()
                .eq(MonitorDataPO::getVoided, false));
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
                .eq(MonitorDataPO::getVoided, false)
                .eq(MonitorDataPO::getReservoirId, reservoirId)
                .ge(MonitorDataPO::getMonitorTime, startTime)
                .le(MonitorDataPO::getMonitorTime, endTime)
                .orderByAsc(MonitorDataPO::getMonitorTime)
                .orderByAsc(MonitorDataPO::getId)
                .last("LIMIT " + Math.max(limit, 1));
        return mapper.selectList(w).stream().map(this::toEntity).toList();
    }

    @Override
    public List<MonitorDataEntity> findLatestTrend(Long reservoirId, int limit) {
        LambdaQueryWrapper<MonitorDataPO> w = new LambdaQueryWrapper<MonitorDataPO>()
                .eq(MonitorDataPO::getVoided, false)
                .eq(MonitorDataPO::getReservoirId, reservoirId)
                .orderByDesc(MonitorDataPO::getMonitorTime)
                .orderByDesc(MonitorDataPO::getId)
                .last("LIMIT " + Math.max(limit, 1));
        List<MonitorDataPO> desc = mapper.selectList(w);
        java.util.List<MonitorDataEntity> result = new java.util.ArrayList<>(desc.size());
        for (int i = desc.size() - 1; i >= 0; i--) {
            result.add(toEntity(desc.get(i)));
        }
        return result;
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
                .eq(MonitorDataPO::getVoided, false)
                .isNotNull(MonitorDataPO::getWaterLevel)
                .orderByDesc(MonitorDataPO::getMonitorTime)
                .last("LIMIT 1"));
        return latest == null ? Optional.empty() : Optional.ofNullable(latest.getMonitorTime());
    }

    @Override
    public boolean existsByReservoirAndTime(Long reservoirId, LocalDateTime monitorTime) {
        // 判重只针对有效数据：作废后允许重新录入同一时刻的正确值
        return mapper.selectCount(new LambdaQueryWrapper<MonitorDataPO>()
                .eq(MonitorDataPO::getVoided, false)
                .eq(MonitorDataPO::getReservoirId, reservoirId)
                .eq(MonitorDataPO::getMonitorTime, monitorTime)) > 0;
    }

    @Override
    public List<MonitorDataEntity> findForExport(Long reservoirId, LocalDateTime startTime,
                                                 LocalDateTime endTime, int limit) {
        // 复用列表的时间范围条件（含 voided = 0 与倒序），导出与页面所见保持一致
        return mapper.selectList(timeScopeWrapper(reservoirId, startTime, endTime)
                .last("LIMIT " + Math.max(limit, 1)))
                .stream().map(this::toEntity).toList();
    }

    private LambdaQueryWrapper<MonitorDataPO> timeScopeWrapper(Long reservoirId,
                                                               LocalDateTime startTime,
                                                               LocalDateTime endTime) {
        LambdaQueryWrapper<MonitorDataPO> w = new LambdaQueryWrapper<>();
        w.eq(MonitorDataPO::getVoided, false);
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
        e.setVersion(p.getVersion() == null ? 0 : p.getVersion());
        e.setVoided(Boolean.TRUE.equals(p.getVoided()));
        e.setVoidReason(p.getVoidReason());
        e.setVoidedBy(p.getVoidedBy());
        e.setVoidTime(p.getVoidTime());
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
        p.setVersion(e.getVersion());
        p.setVoided(e.isVoided());
        p.setVoidReason(e.getVoidReason());
        p.setVoidedBy(e.getVoidedBy());
        p.setVoidTime(e.getVoidTime());
        return p;
    }
}
