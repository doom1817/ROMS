package com.reservoir.api.dto;

/**
 * 角色响应视图。
 *
 * @author kdoom
 */
public record RoleResponse(Long id, String roleName, String roleCode, String description) {
}
