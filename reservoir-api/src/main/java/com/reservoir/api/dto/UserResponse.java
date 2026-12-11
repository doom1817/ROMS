package com.reservoir.api.dto;

import java.time.LocalDateTime;

/**
 * 用户响应视图，不包含密码摘要。
 *
 * @author kdoom
 */
public record UserResponse(
        Long id,
        String username,
        String realName,
        String phone,
        Long roleId,
        String roleName,
        Integer status,
        LocalDateTime createTime) {
}
