package com.reservoir.infrastructure.token;

import com.reservoir.domain.user.adapter.repository.ITokenStore;
import com.reservoir.types.context.LoginUser;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 登录令牌服务（内存存储，默认 24 小时过期）。
 * <p>放在 infrastructure 而不是 domain：会话存储属于基础设施能力，领域层不应感知。
 * 已知限制：进程重启后全部令牌失效，毕设场景可接受；若要持久化，替换本类实现即可。
 */
@Service
public class TokenService implements ITokenStore {

    static final long DEFAULT_TTL_MILLIS = 24 * 60 * 60 * 1000L;

    private final long ttlMillis;
    private final Map<String, TokenEntry> tokens = new ConcurrentHashMap<>();

    public TokenService() {
        this(DEFAULT_TTL_MILLIS);
    }

    /** 供单元测试指定 TTL */
    public TokenService(long ttlMillis) {
        this.ttlMillis = ttlMillis;
    }

    public String createToken(LoginUser user) {
        String token = UUID.randomUUID().toString().replace("-", "");
        tokens.put(token, new TokenEntry(user, System.currentTimeMillis() + ttlMillis));
        return token;
    }

    public LoginUser getUser(String token) {
        if (token == null) {
            return null;
        }
        TokenEntry entry = tokens.get(token);
        if (entry == null) {
            return null;
        }
        if (entry.expiresAt() < System.currentTimeMillis()) {
            tokens.remove(token);
            return null;
        }
        return entry.user();
    }

    public void remove(String token) {
        if (token != null) {
            tokens.remove(token);
        }
    }

    public void removeByUserId(Long userId) {
        if (userId != null) {
            tokens.entrySet().removeIf(entry -> userId.equals(entry.getValue().user().id()));
        }
    }

    /** 定期清理已过期但长期未被访问的会话，避免内存 Map 无限增长 */
    @Scheduled(fixedDelayString = "${app.token.cleanup-interval-ms:3600000}")
    public int evictExpired() {
        long now = System.currentTimeMillis();
        int[] removed = {0};
        tokens.entrySet().removeIf(entry -> {
            if (entry.getValue().expiresAt() < now) {
                removed[0]++;
                return true;
            }
            return false;
        });
        return removed[0];
    }

    private record TokenEntry(LoginUser user, long expiresAt) {
    }
}
