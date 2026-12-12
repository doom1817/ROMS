package com.reservoir.domain.user.adapter.repository;

import com.reservoir.types.context.LoginUser;

/**
 * 登录令牌存储端口：由 infrastructure 层提供具体实现（当前为内存表，后续可无侵入切换）。
 */
public interface ITokenStore {

    String createToken(LoginUser user);

    LoginUser getUser(String token);

    void remove(String token);

    void removeByUserId(Long userId);
}
