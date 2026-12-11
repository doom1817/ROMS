package com.reservoir.trigger.http;

import com.reservoir.api.dto.LoginRequest;
import com.reservoir.application.service.UserAppService;
import com.reservoir.infrastructure.token.TokenService;
import com.reservoir.trigger.interceptor.AuthInterceptor;
import com.reservoir.types.common.ApiResponse;
import com.reservoir.types.context.LoginUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 认证接口：登录、登出、当前用户。
 */
@Tag(name = "认证")
@RestController
@RequestMapping("/auth")
@Validated
public class AuthController {

    private final UserAppService userAppService;
    private final TokenService tokenService;

    public AuthController(UserAppService userAppService, TokenService tokenService) {
        this.userAppService = userAppService;
        this.tokenService = tokenService;
    }

    @SecurityRequirements
    @Operation(summary = "账号登录", description = "公开接口：校验用户名密码，返回 token 与用户信息；失败统一提示\"用户名或密码错误\"")
    @PostMapping("/login")
    public ApiResponse<Map<String, Object>> login(@Valid @RequestBody LoginRequest request) {
        return ApiResponse.success(userAppService.login(request.username(), request.password()));
    }

    @Operation(summary = "退出登录")
    @PostMapping("/logout")
    public ApiResponse<Void> logout(@RequestHeader(value = "Authorization", required = false) String authorization) {
        if (authorization != null && authorization.startsWith("Bearer ")) {
            tokenService.remove(authorization.substring(7));
        }
        return ApiResponse.success(null);
    }

    @Operation(summary = "获取当前登录用户")
    @GetMapping("/me")
    public ApiResponse<LoginUser> me(
            @RequestAttribute(AuthInterceptor.ATTR_LOGIN_USER) LoginUser user) {
        return ApiResponse.success(user);
    }
}
