package com.reservoir.application.service;

import com.reservoir.domain.log.adapter.repository.IOperationLogRepository;
import com.reservoir.domain.log.model.entity.OperationLogEntity;
import com.reservoir.types.common.PageResult;
import com.reservoir.types.exception.BusinessException;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 操作日志查询服务（P3）。只读——写入由 {@code OperationLogAspect} 负责，
 * 业务代码不应调用本类的写方法（本类也不提供）。
 */
@Service
public class OperationLogAppService {

    private final IOperationLogRepository repository;

    public OperationLogAppService(IOperationLogRepository repository) {
        this.repository = repository;
    }

    public PageResult<OperationLogEntity> page(String targetType, Long targetId, Long userId,
                                               LocalDateTime startTime, LocalDateTime endTime,
                                               long current, long size) {
        if (startTime != null && endTime != null && startTime.isAfter(endTime)) {
            throw new BusinessException(400, "开始时间不能晚于结束时间");
        }
        int offset = (int) Math.max(0, (current - 1) * size);
        List<OperationLogEntity> records = repository.findPage(
                targetType, targetId, userId, startTime, endTime, offset, (int) size);
        long total = repository.countPage(targetType, targetId, userId, startTime, endTime);
        return new PageResult<>(records, total, current, size);
    }
}
