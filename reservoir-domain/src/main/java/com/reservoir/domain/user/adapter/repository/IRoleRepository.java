package com.reservoir.domain.user.adapter.repository;

import com.reservoir.domain.user.model.entity.SysRoleEntity;

import java.util.List;
import java.util.Optional;

/**
 * 角色仓储端口。角色为系统内置数据，只读。
 */
public interface IRoleRepository {

    List<SysRoleEntity> findAll();

    Optional<SysRoleEntity> findById(Long id);

    Optional<SysRoleEntity> findByCode(String roleCode);
}
