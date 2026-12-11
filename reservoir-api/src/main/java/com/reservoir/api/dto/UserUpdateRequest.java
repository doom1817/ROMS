package com.reservoir.api.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * 修改用户请求参数，不含密码与登录账号。
 *
 * @author kdoom
 */
public record UserUpdateRequest(
        @NotBlank @Size(max = 50) String realName,
        @Size(max = 20) String phone,
        @NotNull Long roleId,
        @NotNull @Min(0) @Max(1) Integer status) {
}
