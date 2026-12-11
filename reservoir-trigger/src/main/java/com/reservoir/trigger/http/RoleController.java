package com.reservoir.trigger.http;

import com.reservoir.api.dto.RoleResponse;
import com.reservoir.application.service.UserAppService;
import com.reservoir.types.annotations.RequireRoles;
import com.reservoir.types.common.ApiResponse;
import com.reservoir.types.common.RoleCodes;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 系统角色接口，供用户管理下拉选择，仅系统管理员可用。
 */
@Tag(name = "角色管理")
@RestController
@RequestMapping("/roles")
@RequireRoles(RoleCodes.ADMIN)
public class RoleController {

    private final UserAppService userAppService;

    public RoleController(UserAppService userAppService) {
        this.userAppService = userAppService;
    }

    @Operation(summary = "角色列表", description = "需要 ADMIN 角色")
    @GetMapping
    public ApiResponse<List<RoleResponse>> list() {
        return ApiResponse.success(userAppService.listRoles());
    }
}
