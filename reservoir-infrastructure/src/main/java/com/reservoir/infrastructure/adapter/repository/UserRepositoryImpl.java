package com.reservoir.infrastructure.adapter.repository;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.reservoir.domain.user.adapter.repository.IUserRepository;
import com.reservoir.domain.user.model.entity.SysUserEntity;
import com.reservoir.infrastructure.dao.mapper.SysUserMapper;
import com.reservoir.infrastructure.dao.po.SysUserPO;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

/**
 * 用户仓储实现。PO 与领域实体的转换在本类内闭合，领域层不感知 MyBatis。
 * 当前 sys_user 表尚无 version / voided 列，转换时给默认值，待 P1a 补列后启用。
 */
@Repository
public class UserRepositoryImpl implements IUserRepository {

    private final SysUserMapper mapper;

    public UserRepositoryImpl(SysUserMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public Optional<SysUserEntity> findById(Long id) {
        return Optional.ofNullable(mapper.selectById(id)).map(this::toEntity);
    }

    @Override
    public Optional<SysUserEntity> findByUsername(String username) {
        return Optional.ofNullable(mapper.findByUsername(username)).map(this::toEntity);
    }

    @Override
    public List<SysUserEntity> findAll() {
        return mapper.selectList(new LambdaQueryWrapper<SysUserPO>().orderByAsc(SysUserPO::getId))
                .stream().map(this::toEntity).toList();
    }

    @Override
    public List<SysUserEntity> findPage(String keyword, int offset, int size) {
        Page<SysUserPO> page = new Page<>(offset / Math.max(size, 1) + 1L, size);
        page.setSearchCount(false);
        return mapper.selectPage(page, keywordWrapper(keyword))
                .getRecords().stream().map(this::toEntity).toList();
    }

    @Override
    public long countPage(String keyword) {
        return mapper.selectCount(keywordWrapper(keyword));
    }

    @Override
    public SysUserEntity save(SysUserEntity entity) {
        SysUserPO po = toPO(entity);
        if (po.getId() == null) {
            mapper.insert(po);
        } else {
            mapper.updateById(po);
        }
        entity.setId(po.getId());
        return entity;
    }

    @Override
    public void deleteById(Long id) {
        mapper.deleteById(id);
    }

    @Override
    public long countByRoleIdAndStatus(Long roleId, Integer status, Long excludeUserId) {
        LambdaQueryWrapper<SysUserPO> w = new LambdaQueryWrapper<SysUserPO>()
                .eq(SysUserPO::getRoleId, roleId)
                .eq(SysUserPO::getStatus, status);
        if (excludeUserId != null) {
            w.ne(SysUserPO::getId, excludeUserId);
        }
        return mapper.selectCount(w);
    }

    private LambdaQueryWrapper<SysUserPO> keywordWrapper(String keyword) {
        LambdaQueryWrapper<SysUserPO> w = new LambdaQueryWrapper<>();
        if (keyword != null && !keyword.isBlank()) {
            w.and(q -> q.like(SysUserPO::getUsername, keyword)
                    .or().like(SysUserPO::getRealName, keyword));
        }
        w.orderByDesc(SysUserPO::getId);
        return w;
    }

    private SysUserEntity toEntity(SysUserPO p) {
        SysUserEntity e = new SysUserEntity();
        e.setId(p.getId());
        e.setUsername(p.getUsername());
        e.setPasswordHash(p.getPasswordHash());
        e.setRealName(p.getRealName());
        e.setPhone(p.getPhone());
        e.setRoleId(p.getRoleId());
        e.setStatus(p.getStatus());
        e.setCreateTime(p.getCreateTime());
        e.setVersion(0);
        e.setVoided(false);
        return e;
    }

    private SysUserPO toPO(SysUserEntity e) {
        SysUserPO p = new SysUserPO();
        p.setId(e.getId());
        p.setUsername(e.getUsername());
        p.setPasswordHash(e.getPasswordHash());
        p.setRealName(e.getRealName());
        p.setPhone(e.getPhone());
        p.setRoleId(e.getRoleId());
        p.setStatus(e.getStatus());
        p.setCreateTime(e.getCreateTime());
        return p;
    }
}
