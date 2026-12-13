package com.reservoir.infrastructure.dao.po;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 持久化登录令牌表（sys_user_token），支持服务重启后会话保留与按用户即时失效。
 */
@Data
@TableName("sys_user_token")
public class SysUserTokenPO {

    @TableId(type = IdType.INPUT)
    private String token;

    private Long userId;

    private String username;

    private String realName;

    private String roleCode;

    private LocalDateTime expiresAt;

    private LocalDateTime createTime;
}
