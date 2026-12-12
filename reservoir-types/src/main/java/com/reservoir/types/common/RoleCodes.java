package com.reservoir.types.common;

/**
 * 系统角色编码常量，与 sys_role.role_code 及权限矩阵（docs/design/后端设计.md §4.2）对应。
 */
public final class RoleCodes {
    public static final String ADMIN = "ADMIN";
    public static final String MANAGER = "MANAGER";
    public static final String INSPECTOR = "INSPECTOR";

    private RoleCodes() {
    }
}
