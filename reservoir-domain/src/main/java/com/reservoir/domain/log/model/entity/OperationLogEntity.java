package com.reservoir.domain.log.model.entity;

import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;

/**
 * 操作日志领域实体（P3）。一条记录代表"某人在某时刻对某业务对象做了一次什么动作"。
 *
 * <p>{@code userName} 是冗余字段：日志是审计证据，用户被改名或停用后仍需能读出是谁做的，
 * 不能只存 user_id 依赖关联查询。
 */
@Getter
@Setter
public class OperationLogEntity {

    private Long id;
    private Long userId;
    private String userName;
    private String module;
    private String action;
    private String targetType;
    private Long targetId;
    private String detail;
    private String ip;
    private LocalDateTime createTime;

    public OperationLogEntity() {
        this.createTime = LocalDateTime.now();
    }
}
