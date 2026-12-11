package com.reservoir.trigger.interceptor;

import com.reservoir.infrastructure.token.TokenService;
import com.reservoir.trigger.handler.ResponseWriter;
import com.reservoir.types.context.CurrentUser;
import com.reservoir.types.context.LoginUser;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

import java.io.IOException;

/**
 * 认证拦截器：校验 Bearer Token，把登录用户同时写入请求属性与 {@link CurrentUser}。
 * <p>afterCompletion 必须清理 ThreadLocal，否则线程池复用时会把上一个请求的身份
 * 带给下一个请求，造成越权。
 */
@Component
public class AuthInterceptor implements HandlerInterceptor {

    public static final String ATTR_LOGIN_USER = "loginUser";

    private final TokenService tokenService;

    public AuthInterceptor(TokenService tokenService) {
        this.tokenService = tokenService;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler)
            throws IOException {
        String authorization = request.getHeader("Authorization");
        if (authorization != null && authorization.startsWith("Bearer ")) {
            LoginUser user = tokenService.getUser(authorization.substring(7));
            if (user != null) {
                request.setAttribute(ATTR_LOGIN_USER, user);
                CurrentUser.set(user);
                return true;
            }
        }
        ResponseWriter.write(response, 401, "未登录或登录已过期");
        return false;
    }

    @Override
    public void afterCompletion(HttpServletRequest request, HttpServletResponse response,
                                Object handler, Exception ex) {
        CurrentUser.clear();
    }
}
