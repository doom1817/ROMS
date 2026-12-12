package com.reservoir.trigger.http;

import com.reservoir.api.dto.WorkbenchTodosResponse;
import com.reservoir.application.service.WorkbenchAppService;
import com.reservoir.trigger.interceptor.AuthInterceptor;
import com.reservoir.types.common.ApiResponse;
import com.reservoir.types.context.LoginUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 个人工作台待办聚合接口（P2-3）：对所有登录角色开放，按角色返回各自高优先级待办。
 */
@Tag(name = "个人工作台")
@RestController
@RequestMapping("/workbench")
public class WorkbenchController {

    private final WorkbenchAppService workbenchAppService;

    public WorkbenchController(WorkbenchAppService workbenchAppService) {
        this.workbenchAppService = workbenchAppService;
    }

    @Operation(summary = "获取当前角色待办汇总",
            description = "ADMIN/MANAGER 返回未处理预警、待分派/待复核/逾期隐患与故障设备汇总；INSPECTOR 返回指派给本人的处理中隐患（标注退回/临期/逾期）及今日巡检数")
    @GetMapping("/todos")
    public ApiResponse<WorkbenchTodosResponse> todos(
            @RequestAttribute(AuthInterceptor.ATTR_LOGIN_USER) LoginUser user) {
        return ApiResponse.success(workbenchAppService.todos(user));
    }
}
