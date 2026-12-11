package com.reservoir.types.context;

/**
 * 当前登录用户。由 trigger 层的认证拦截器解析 Token 后写入 {@link CurrentUser}，
 * 供应用服务、领域服务读取身份与角色，避免各层重复解析请求头。
 */
public record LoginUser(Long id, String username, String realName, String roleCode) {
}
