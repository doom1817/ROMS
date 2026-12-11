package com.reservoir.infrastructure.dao.po;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;
import lombok.Data;

/**
 * SysUserPO，对应表 sys_user，字段与旧工程 SysUser 完全一致。
 *
 * <p>仅负责数据库列映射，不含任何业务规则；与领域实体之间的转换由
 * infrastructure 的仓储实现完成。改进方案新增列（version、voided、
 * 隐患四态字段等）在对应开发阶段随 schema.sql 一并补齐，此处不提前声明，
 * 以免在当前数据库上出现 Unknown column。
 */
@Data
@TableName("sys_user")
public class SysUserPO {
    @TableId(type = IdType.AUTO)
    private Long id;

    private String username;

    @TableField("password_hash")
    private String passwordHash;

    private String realName;

    private String phone;

    private Long roleId;

    private Integer status;

    private LocalDateTime createTime;
}
