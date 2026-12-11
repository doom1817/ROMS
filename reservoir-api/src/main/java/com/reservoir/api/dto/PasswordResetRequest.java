package com.reservoir.api.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 重置密码请求参数。
 *
 * @author kdoom
 */
public record PasswordResetRequest(@NotBlank @Size(min = 6, max = 64) String newPassword) {
}
