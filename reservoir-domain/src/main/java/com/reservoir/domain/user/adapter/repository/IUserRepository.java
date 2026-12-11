package com.reservoir.domain.user.adapter.repository;

import com.reservoir.domain.user.model.entity.SysUserEntity;
import java.util.Optional;
import java.util.List;

/** SysUserEntity 仓储端口，实现由 infrastructure 提供，查询默认排除作废数据。 */
public interface IUserRepository {
        Optional<SysUserEntity> findById(Long id);
    Optional<SysUserEntity> findByUsername(String username);

    /** 全量列表（旧接口 GET /users 返回全部，不分页） */
    List<SysUserEntity> findAll();
    List<SysUserEntity> findPage(String keyword, int offset, int size);
    long countPage(String keyword);
    SysUserEntity save(SysUserEntity entity);
    void deleteById(Long id);

    /** 统计某角色下指定状态的用户数；excludeUserId 非空时排除该用户（判断是否最后一名可用管理员） */
    long countByRoleIdAndStatus(Long roleId, Integer status, Long excludeUserId);
}
