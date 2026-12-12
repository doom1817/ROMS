package com.reservoir.application.service;

import com.reservoir.types.exception.BusinessException;

/**
 * 乐观锁端到端校验：客户端提交的版本与服务端当前版本不一致时拒绝，防止跨请求丢失更新。
 *
 * <p>客户端未传版本（null）时放行，保持对旧调用方的向后兼容；数据库层 WHERE version = ? 仍作最终兜底。
 */
public final class VersionGuard {

    private VersionGuard() {
    }

    /**
     * @param currentVersion 服务端查到的当前版本
     * @param requestVersion 客户端提交的版本，null 表示旧调用方未传，跳过校验
     */
    public static void check(Integer currentVersion, Integer requestVersion) {
        if (requestVersion == null) {
            return;
        }
        if (!java.util.Objects.equals(currentVersion, requestVersion)) {
            throw new BusinessException(409, "数据已被他人修改，请刷新后重试");
        }
    }
}
