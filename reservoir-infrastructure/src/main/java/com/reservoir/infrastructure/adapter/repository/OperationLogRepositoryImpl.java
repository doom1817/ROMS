package com.reservoir.infrastructure.adapter.repository;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.reservoir.domain.log.adapter.repository.IOperationLogRepository;
import com.reservoir.domain.log.model.entity.OperationLogEntity;
import com.reservoir.infrastructure.dao.mapper.OperationLogMapper;
import com.reservoir.infrastructure.dao.po.OperationLogPO;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;

@Repository
public class OperationLogRepositoryImpl implements IOperationLogRepository {

    private final OperationLogMapper mapper;

    public OperationLogRepositoryImpl(OperationLogMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public void save(OperationLogEntity entity) {
        OperationLogPO po = new OperationLogPO();
        po.setUserId(entity.getUserId());
        po.setUserName(entity.getUserName());
        po.setModule(entity.getModule());
        po.setAction(entity.getAction());
        po.setTargetType(entity.getTargetType());
        po.setTargetId(entity.getTargetId());
        po.setDetail(entity.getDetail());
        po.setIp(entity.getIp());
        po.setCreateTime(entity.getCreateTime());
        mapper.insert(po);
        entity.setId(po.getId());
    }

    @Override
    public List<OperationLogEntity> findPage(String targetType, Long targetId, Long userId,
                                             LocalDateTime startTime, LocalDateTime endTime,
                                             int offset, int size) {
        return mapper.selectList(buildQuery(targetType, targetId, userId, startTime, endTime)
                        .orderByDesc(OperationLogPO::getCreateTime)
                        .orderByDesc(OperationLogPO::getId)
                        .last("LIMIT " + Math.max(0, offset) + ", " + Math.max(1, size)))
                .stream().map(this::toEntity).toList();
    }

    @Override
    public long countPage(String targetType, Long targetId, Long userId,
                          LocalDateTime startTime, LocalDateTime endTime) {
        return mapper.selectCount(buildQuery(targetType, targetId, userId, startTime, endTime));
    }

    private LambdaQueryWrapper<OperationLogPO> buildQuery(String targetType, Long targetId, Long userId,
                                                          LocalDateTime startTime, LocalDateTime endTime) {
        return new LambdaQueryWrapper<OperationLogPO>()
                .eq(targetType != null && !targetType.isBlank(), OperationLogPO::getTargetType, targetType)
                .eq(targetId != null, OperationLogPO::getTargetId, targetId)
                .eq(userId != null, OperationLogPO::getUserId, userId)
                .ge(startTime != null, OperationLogPO::getCreateTime, startTime)
                .le(endTime != null, OperationLogPO::getCreateTime, endTime);
    }

    private OperationLogEntity toEntity(OperationLogPO p) {
        OperationLogEntity e = new OperationLogEntity();
        e.setId(p.getId());
        e.setUserId(p.getUserId());
        e.setUserName(p.getUserName());
        e.setModule(p.getModule());
        e.setAction(p.getAction());
        e.setTargetType(p.getTargetType());
        e.setTargetId(p.getTargetId());
        e.setDetail(p.getDetail());
        e.setIp(p.getIp());
        e.setCreateTime(p.getCreateTime());
        return e;
    }
}
