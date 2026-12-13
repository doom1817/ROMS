package com.reservoir.api.dto;

/**
 * 启用员工精简选项视图（供隐患分派、巡检与审计筛选下拉选人使用）。
 * 不暴露手机号、密码摘要等敏感字段。
 */
public record UserOptionResponse(
        Long id,
        String username,
        String realName,
        String roleCode,
        String roleName) {
}
