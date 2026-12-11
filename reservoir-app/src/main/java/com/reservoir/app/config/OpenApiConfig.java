package com.reservoir.app.config;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import io.swagger.v3.oas.models.servers.Server;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.List;

/**
 * SpringDoc OpenAPI（Swagger 3）接口文档配置。
 */
@Configuration
public class OpenApiConfig {

    static final String BEARER_AUTH = "BearerAuth";

    @Bean
    public OpenAPI openAPI() {
        return new OpenAPI()
                .info(new Info()
                        .title("水库运行管理系统 API")
                        .description("水库运行管理系统接口文档，涵盖：水库台账、监测数据、预警联动、巡检管理、隐患管理、"
                                + "设备管理、用户认证、AI 报告等模块。"
                                + "除登录、健康检查等公开接口外，均需在请求头携带 Authorization: Bearer <token>。")
                        .version("v0.0.1"))
                .servers(List.of(new Server().url("/api").description("默认部署（上下文路径 /api）")))
                .components(new Components().addSecuritySchemes(BEARER_AUTH,
                        new SecurityScheme()
                                .type(SecurityScheme.Type.HTTP)
                                .scheme("bearer")
                                .description("登录接口返回的 token 直接填入，无需手动加 Bearer 前缀")))
                .addSecurityItem(new SecurityRequirement().addList(BEARER_AUTH));
    }
}
