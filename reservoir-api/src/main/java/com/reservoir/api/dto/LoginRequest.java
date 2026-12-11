package com.reservoir.api.dto;

import jakarta.validation.constraints.NotBlank;

/**
 * 登录请求参数。
 *
 * @author kdoom
 */
public record LoginRequest(@NotBlank String username, @NotBlank String password) {
}
