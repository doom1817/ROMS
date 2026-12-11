package com.reservoir.domain.user.model.entity;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 系统角色领域实体。角色数量固定（ADMIN / MANAGER / INSPECTOR），
 * 由 sys_role 表初始化数据提供，不支持运行时增删。
 */
@Data
public class SysRoleEntity {
    private Long id;
    private String roleName;
    private String roleCode;
    private String description;
    private LocalDateTime createTime;
}
