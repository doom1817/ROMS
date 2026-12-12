package com.reservoir.apptest.service;

import com.reservoir.infrastructure.token.TokenService;
import com.reservoir.types.context.LoginUser;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * 登录令牌服务单元测试：过期、注销与按用户失效。
 */
class TokenServiceTest {

    @Test
    void shouldExpireTokenAfterTtl() throws InterruptedException {
        TokenService service = new TokenService(50);
        String token = service.createToken(new LoginUser(1L, "admin", "管理员", "ADMIN"));
        assertNotNull(service.getUser(token));
        Thread.sleep(80);
        assertNull(service.getUser(token));
    }

    @Test
    void shouldInvalidateTokenOnLogout() {
        TokenService service = new TokenService();
        String token = service.createToken(new LoginUser(1L, "admin", "管理员", "ADMIN"));
        assertNotNull(service.getUser(token));
        service.remove(token);
        assertNull(service.getUser(token));
    }

    @Test
    void shouldInvalidateOnlyTargetUserTokens() {
        TokenService service = new TokenService();
        String adminToken = service.createToken(new LoginUser(1L, "admin", "管理员", "ADMIN"));
        String managerToken = service.createToken(new LoginUser(2L, "manager", "水库管理员", "MANAGER"));
        service.removeByUserId(2L);
        assertNull(service.getUser(managerToken));
        assertEquals("admin", service.getUser(adminToken).username());
    }

    @Test
    void shouldEvictExpiredTokensOnScheduledCleanup() throws InterruptedException {
        TokenService service = new TokenService(50);
        service.createToken(new LoginUser(1L, "admin", "管理员", "ADMIN"));
        service.createToken(new LoginUser(2L, "manager", "水库管理员", "MANAGER"));
        Thread.sleep(80);
        assertEquals(2, service.evictExpired());
        assertEquals(0, service.evictExpired());
    }
}
