package com.reservoir.infrastructure.dao.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.reservoir.infrastructure.dao.po.SysUserPO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;

/**
 * SysUser 数据访问接口，泛型为 SysUserPO。
 * 由启动类 @MapperScan("com.reservoir.infrastructure.dao.mapper") 统一注册。
 */
@Mapper
public interface SysUserMapper extends BaseMapper<SysUserPO> {
    /** 按用户名查询（登录用）。 */
    @Select("SELECT * FROM sys_user WHERE username = #{username} LIMIT 1")
    SysUserPO findByUsername(String username);
}
