package com.reservoir.app.config;

import com.reservoir.trigger.interceptor.AuthInterceptor;
import com.reservoir.trigger.interceptor.RoleInterceptor;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Web MVC 配置：注册认证与角色拦截器。
 * <p>/uploads/** 必须放行——图片通过 &lt;img src&gt; 访问，浏览器不会携带 Bearer Token，
 * 若被拦截会表现为"上传成功但图片显示不出来"。
 */
@Configuration
public class WebMvcConfig implements WebMvcConfigurer {

    private final AuthInterceptor authInterceptor;
    private final RoleInterceptor roleInterceptor;

    public WebMvcConfig(AuthInterceptor authInterceptor, RoleInterceptor roleInterceptor) {
        this.authInterceptor = authInterceptor;
        this.roleInterceptor = roleInterceptor;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(authInterceptor).addPathPatterns("/**")
                .excludePathPatterns("/auth/login", "/error", "/health",
                        "/", "/doc.html", "/swagger-ui.html", "/swagger-ui/**",
                        "/v3/api-docs/**", "/webjars/**", "/favicon.ico",
                        "/uploads/**");
        registry.addInterceptor(roleInterceptor).addPathPatterns("/**");
    }
}
