package com.reservoir.infrastructure.adapter.repository;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.reservoir.domain.user.adapter.repository.IRoleRepository;
import com.reservoir.domain.user.model.entity.SysRoleEntity;
import com.reservoir.infrastructure.dao.mapper.SysRoleMapper;
import com.reservoir.infrastructure.dao.po.SysRolePO;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

/**
 * 角色仓储实现，只读。
 */
@Repository
public class RoleRepositoryImpl implements IRoleRepository {

    private final SysRoleMapper mapper;

    public RoleRepositoryImpl(SysRoleMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public List<SysRoleEntity> findAll() {
        return mapper.selectList(new LambdaQueryWrapper<SysRolePO>().orderByAsc(SysRolePO::getId))
                .stream().map(this::toEntity).toList();
    }

    @Override
    public Optional<SysRoleEntity> findById(Long id) {
        return Optional.ofNullable(mapper.selectById(id)).map(this::toEntity);
    }

    @Override
    public Optional<SysRoleEntity> findByCode(String roleCode) {
        return Optional.ofNullable(mapper.selectOne(new LambdaQueryWrapper<SysRolePO>()
                .eq(SysRolePO::getRoleCode, roleCode).last("LIMIT 1"))).map(this::toEntity);
    }

    private SysRoleEntity toEntity(SysRolePO p) {
        SysRoleEntity e = new SysRoleEntity();
        e.setId(p.getId());
        e.setRoleName(p.getRoleName());
        e.setRoleCode(p.getRoleCode());
        e.setDescription(p.getDescription());
        e.setCreateTime(p.getCreateTime());
        return e;
    }
}
