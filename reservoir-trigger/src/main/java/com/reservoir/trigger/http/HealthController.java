package com.reservoir.trigger.http;

import com.reservoir.types.common.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 骨架阶段的连通性探针，用于验证 trigger -> types 的依赖与组件扫描是否正常。
 * 后续接入业务模块时可保留。
 */
@Tag(name = "健康检查")
@RestController
@RequestMapping("/health")
public class HealthController {

    @Operation(summary = "健康检查")
    @GetMapping
    public ApiResponse<String> health() {
        return ApiResponse.success("OK");
    }
}
