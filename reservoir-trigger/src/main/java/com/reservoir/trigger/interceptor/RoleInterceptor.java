package com.reservoir.trigger.interceptor;

import com.reservoir.trigger.handler.ResponseWriter;
import com.reservoir.types.annotations.RequireRoles;
import com.reservoir.types.context.LoginUser;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;

import java.io.IOException;
import java.util.Arrays;

/**
 * 角色权限拦截器：按 {@link RequireRoles} 注解（方法优先，其次类）校验当前登录用户角色，
 * 无权限返回统一 403 JSON。注册在认证拦截器之后，只处理已通过认证的请求。
 */
@Component
public class RoleInterceptor implements HandlerInterceptor {

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler)
            throws IOException {
        if (!(handler instanceof HandlerMethod method)) {
            return true;
        }
        RequireRoles requireRoles = method.getMethodAnnotation(RequireRoles.class);
        if (requireRoles == null) {
            requireRoles = method.getBeanType().getAnnotation(RequireRoles.class);
        }
        if (requireRoles == null) {
            return true;
        }
        LoginUser user = (LoginUser) request.getAttribute(AuthInterceptor.ATTR_LOGIN_USER);
        if (user != null && Arrays.asList(requireRoles.value()).contains(user.roleCode())) {
            return true;
        }
        ResponseWriter.write(response, 403, "无权限访问该接口");
        return false;
    }
}
