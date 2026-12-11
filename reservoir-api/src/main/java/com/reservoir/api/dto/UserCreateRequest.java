package com.reservoir.api.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * 新增用户请求参数。password 留空时使用默认密码 123456。
 *
 * @param password 明文密码，仅入参使用，入库前转为 SHA-256 摘要
 * @author kdoom
 */
public record UserCreateRequest(
        @NotBlank @Size(max = 50) String username,
        @NotBlank @Size(max = 50) String realName,
        @Size(max = 20) String phone,
        @NotNull Long roleId,
        @Size(min = 6, max = 64) String password) {
}
