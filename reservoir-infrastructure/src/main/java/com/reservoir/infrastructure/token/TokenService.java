package com.reservoir.infrastructure.token;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.reservoir.domain.user.adapter.repository.ITokenStore;
import com.reservoir.infrastructure.dao.mapper.SysUserTokenMapper;
import com.reservoir.infrastructure.dao.po.SysUserTokenPO;
import com.reservoir.types.context.LoginUser;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 登录令牌服务（默认 24 小时过期）。
 * <p>Spring 运行态持久化到 MySQL 表 {@code sys_user_token}，服务重启后会话不丢失，
 * 且仍支持登出、改角色、停用、重置密码时的按用户即时撤销；
 * 无参/TTL 构造保留内存模式供纯单元测试快速执行。
 */
@Service
public class TokenService implements ITokenStore {

    static final long DEFAULT_TTL_MILLIS = 24 * 60 * 60 * 1000L;

    private final long ttlMillis;
    private final SysUserTokenMapper tokenMapper;
    private final Map<String, TokenEntry> memoryTokens = new ConcurrentHashMap<>();

    @Autowired
    public TokenService(SysUserTokenMapper tokenMapper) {
        this.tokenMapper = tokenMapper;
        this.ttlMillis = DEFAULT_TTL_MILLIS;
    }

    /** 供纯单元测试（不启动数据库）使用 */
    public TokenService() {
        this(DEFAULT_TTL_MILLIS);
    }

    /** 供纯单元测试指定 TTL */
    public TokenService(long ttlMillis) {
        this.tokenMapper = null;
        this.ttlMillis = ttlMillis;
    }

    @Override
    public String createToken(LoginUser user) {
        String token = UUID.randomUUID().toString().replace("-", "");
        if (tokenMapper != null) {
            LocalDateTime now = LocalDateTime.now();
            SysUserTokenPO po = new SysUserTokenPO();
            po.setToken(token);
            po.setUserId(user.id());
            po.setUsername(user.username());
            po.setRealName(user.realName());
            po.setRoleCode(user.roleCode());
            po.setCreateTime(now);
            po.setExpiresAt(now.plus(ttlMillis, ChronoUnit.MILLIS));
            tokenMapper.insert(po);
            return token;
        }
        memoryTokens.put(token, new TokenEntry(user, System.currentTimeMillis() + ttlMillis));
        return token;
    }

    @Override
    public LoginUser getUser(String token) {
        if (token == null || token.isBlank()) {
            return null;
        }
        if (tokenMapper != null) {
            SysUserTokenPO po = tokenMapper.selectById(token);
            if (po == null) {
                return null;
            }
            if (po.getExpiresAt() == null || po.getExpiresAt().isBefore(LocalDateTime.now())) {
                tokenMapper.deleteById(token);
                return null;
            }
            return new LoginUser(po.getUserId(), po.getUsername(), po.getRealName(), po.getRoleCode());
        }
        TokenEntry entry = memoryTokens.get(token);
        if (entry == null) {
            return null;
        }
        if (entry.expiresAt() < System.currentTimeMillis()) {
            memoryTokens.remove(token);
            return null;
        }
        return entry.user();
    }

    @Override
    public void remove(String token) {
        if (token == null || token.isBlank()) {
            return;
        }
        if (tokenMapper != null) {
            tokenMapper.deleteById(token);
            return;
        }
        memoryTokens.remove(token);
    }

    @Override
    public void removeByUserId(Long userId) {
        if (userId == null) {
            return;
        }
        if (tokenMapper != null) {
            tokenMapper.delete(new LambdaQueryWrapper<SysUserTokenPO>()
                    .eq(SysUserTokenPO::getUserId, userId));
            return;
        }
        memoryTokens.entrySet().removeIf(entry -> userId.equals(entry.getValue().user().id()));
    }

    /** 定期清理已过期会话 */
    @Scheduled(fixedDelayString = "${app.token.cleanup-interval-ms:3600000}")
    public int evictExpired() {
        if (tokenMapper != null) {
            return tokenMapper.delete(new LambdaQueryWrapper<SysUserTokenPO>()
                    .lt(SysUserTokenPO::getExpiresAt, LocalDateTime.now()));
        }
        long now = System.currentTimeMillis();
        int[] removed = {0};
        memoryTokens.entrySet().removeIf(entry -> {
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
