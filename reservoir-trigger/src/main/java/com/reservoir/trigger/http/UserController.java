package com.reservoir.trigger.http;

import com.reservoir.api.dto.PasswordResetRequest;
import com.reservoir.api.dto.UserCreateRequest;
import com.reservoir.api.dto.UserOptionResponse;
import com.reservoir.api.dto.UserResponse;
import com.reservoir.api.dto.UserUpdateRequest;
import com.reservoir.application.service.UserAppService;
import com.reservoir.trigger.interceptor.AuthInterceptor;
import com.reservoir.types.annotations.RequireRoles;
import com.reservoir.types.common.ApiResponse;
import com.reservoir.types.common.RoleCodes;
import com.reservoir.types.context.LoginUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 系统用户管理接口，仅系统管理员可用。响应不含密码摘要。
 */
@Tag(name = "用户管理")
@RestController
@RequestMapping("/users")
@RequireRoles(RoleCodes.ADMIN)
public class UserController {

    private final UserAppService userAppService;

    public UserController(UserAppService userAppService) {
        this.userAppService = userAppService;
    }

    @Operation(summary = "启用员工选项", description = "供 ADMIN/MANAGER 下拉选择责任人或筛选人员，仅返回启用账号且不含手机号")
    @GetMapping("/options")
    @RequireRoles({RoleCodes.ADMIN, RoleCodes.MANAGER})
    public ApiResponse<List<UserOptionResponse>> options() {
        return ApiResponse.success(userAppService.listEnabledOptions());
    }

    @Operation(summary = "用户列表", description = "需要 ADMIN 角色；不返回密码摘要")
    @GetMapping
    public ApiResponse<List<UserResponse>> list() {
        return ApiResponse.success(userAppService.list());
    }

    @Operation(summary = "用户详情", description = "需要 ADMIN 角色")
    @GetMapping("/{id}")
    public ApiResponse<UserResponse> detail(@PathVariable Long id) {
        return ApiResponse.success(userAppService.detail(id));
    }

    @Operation(summary = "新增用户", description = "需要 ADMIN 角色；password 留空时默认为 123456；登录账号唯一")
    @PostMapping
    public ApiResponse<UserResponse> create(@Valid @RequestBody UserCreateRequest request) {
        return ApiResponse.success(userAppService.create(request));
    }

    @Operation(summary = "修改用户", description = "需要 ADMIN 角色；可修改姓名、电话、角色与状态；禁用后该用户存量登录立即失效")
    @PutMapping("/{id}")
    public ApiResponse<UserResponse> update(@PathVariable Long id,
                                            @Valid @RequestBody UserUpdateRequest request) {
        return ApiResponse.success(userAppService.update(id, request));
    }

    @Operation(summary = "重置密码", description = "需要 ADMIN 角色；重置后该用户存量登录立即失效")
    @PutMapping("/{id}/password")
    public ApiResponse<Void> resetPassword(@PathVariable Long id,
                                           @Valid @RequestBody PasswordResetRequest request) {
        userAppService.resetPassword(id, request);
        return ApiResponse.success(null);
    }

    @Operation(summary = "删除用户", description = "需要 ADMIN 角色；存在关联巡检/隐患/报告数据或为最后一名可用管理员时拒绝删除")
    @DeleteMapping("/{id}")
    public ApiResponse<Void> delete(@PathVariable Long id,
                                    @RequestAttribute(AuthInterceptor.ATTR_LOGIN_USER) LoginUser operator) {
        userAppService.delete(id, operator.id());
        return ApiResponse.success(null);
    }
}
