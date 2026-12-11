package com.reservoir.types.context;

import com.reservoir.types.exception.BusinessException;

/**
 * 当前请求的登录用户持有器（ThreadLocal）。
 * <p>写入方：trigger 层的认证拦截器 preHandle；
 * 清理方：同一拦截器的 afterCompletion。**必须清理**，否则线程池复用时会把上一个
 * 请求的用户身份带给下一个请求，造成越权。
 */
public final class CurrentUser {

    private static final ThreadLocal<LoginUser> HOLDER = new ThreadLocal<>();

    private CurrentUser() {
    }

    public static void set(LoginUser user) {
        HOLDER.set(user);
    }

    /** 未登录时抛 401，调用方无需自行判空 */
    public static LoginUser get() {
        LoginUser user = HOLDER.get();
        if (user == null) {
            throw new BusinessException(401, "未登录或登录已失效");
        }
        return user;
    }

    public static LoginUser getOrNull() {
        return HOLDER.get();
    }

    public static void clear() {
        HOLDER.remove();
    }
}
