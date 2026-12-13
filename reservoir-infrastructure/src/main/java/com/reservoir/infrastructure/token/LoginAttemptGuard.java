package com.reservoir.infrastructure.token;

import com.reservoir.domain.user.adapter.repository.ILoginAttemptGuard;
import com.reservoir.types.exception.BusinessException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 登录防暴力破解保护实现：默认连续失败 5 次锁定 15 分钟，支持配置覆盖与定期清理过期记录。
 */
@Component
public class LoginAttemptGuard implements ILoginAttemptGuard {

    private final int maxFailedAttempts;
    private final long lockDurationMillis;
    private final Map<String, AttemptRecord> attempts = new ConcurrentHashMap<>();

    @Autowired
    public LoginAttemptGuard(
            @Value("${app.auth.max-failed-attempts:5}") int maxFailedAttempts,
            @Value("${app.auth.lock-minutes:15}") long lockMinutes) {
        this.maxFailedAttempts = Math.max(1, maxFailedAttempts);
        this.lockDurationMillis = Math.max(1L, lockMinutes) * 60_000L;
    }

    /** 供单元测试直接指定毫秒级锁定时长 */
    public static LoginAttemptGuard withMillis(int maxFailedAttempts, long lockDurationMillis) {
        LoginAttemptGuard guard = new LoginAttemptGuard(maxFailedAttempts, 1);
        return new LoginAttemptGuard(maxFailedAttempts, lockDurationMillis, true);
    }

    private LoginAttemptGuard(int maxFailedAttempts, long lockDurationMillis, boolean rawMillis) {
        this.maxFailedAttempts = Math.max(1, maxFailedAttempts);
        this.lockDurationMillis = Math.max(1L, lockDurationMillis);
    }

    @Override
    public void checkNotLocked(String username) {
        String key = normalize(username);
        if (key == null) {
            return;
        }
        AttemptRecord rec = attempts.get(key);
        if (rec == null || rec.lockedUntil() == 0L) {
            return;
        }
        long now = System.currentTimeMillis();
        if (rec.lockedUntil() > now) {
            throw lockedException(rec.lockedUntil() - now);
        }
        // 锁定期已过，自动清理
        attempts.remove(key, rec);
    }

    @Override
    public void recordFailure(String username) {
        String key = normalize(username);
        if (key == null) {
            return;
        }
        long now = System.currentTimeMillis();
        AttemptRecord updated = attempts.compute(key, (k, existing) -> {
            if (existing == null || (existing.lockedUntil() > 0 && existing.lockedUntil() <= now)
                    || (now - existing.lastFailedAt() > lockDurationMillis)) {
                int count = 1;
                long lockedUntil = count >= maxFailedAttempts ? now + lockDurationMillis : 0L;
                return new AttemptRecord(count, now, lockedUntil);
            }
            int nextCount = existing.failedCount() + 1;
            long lockedUntil = nextCount >= maxFailedAttempts ? now + lockDurationMillis : 0L;
            return new AttemptRecord(nextCount, now, lockedUntil);
        });
        if (updated.lockedUntil() > now) {
            throw lockedException(updated.lockedUntil() - now);
        }
    }

    @Override
    public void clear(String username) {
        String key = normalize(username);
        if (key != null) {
            attempts.remove(key);
        }
    }

    @Scheduled(fixedDelayString = "${app.auth.cleanup-interval-ms:1800000}")
    public void evictStale() {
        long now = System.currentTimeMillis();
        attempts.entrySet().removeIf(e -> {
            AttemptRecord r = e.getValue();
            boolean lockExpired = r.lockedUntil() > 0 && r.lockedUntil() <= now;
            boolean idleExpired = r.lockedUntil() == 0 && (now - r.lastFailedAt() > lockDurationMillis);
            return lockExpired || idleExpired;
        });
    }

    private BusinessException lockedException(long remainingMillis) {
        long minutes = Math.max(1L, (remainingMillis + 59_999L) / 60_000L);
        return new BusinessException(429,
                "登录失败次数过多，账号已临时锁定，请 " + minutes + " 分钟后再试或联系管理员重置密码");
    }

    private String normalize(String username) {
        if (username == null || username.isBlank()) {
            return null;
        }
        return username.trim().toLowerCase(Locale.ROOT);
    }

    private record AttemptRecord(int failedCount, long lastFailedAt, long lockedUntil) {
    }
}
