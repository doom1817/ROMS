package com.reservoir.domain.user.adapter.repository;

/**
 * 登录防暴力破解保护端口：按账号统计连续失败次数并在超限时临时锁定。
 */
public interface ILoginAttemptGuard {

    /**
     * 检查账号当前是否处于锁定期；若已锁定则抛出 429 BusinessException。
     */
    void checkNotLocked(String username);

    /**
     * 记录一次登录失败；若达到锁定阈值则立即锁定并抛出 429 BusinessException。
     */
    void recordFailure(String username);

    /**
     * 登录成功、管理员重置密码或重新启用账号时清除失败计数与锁定状态。
     */
    void clear(String username);
}
