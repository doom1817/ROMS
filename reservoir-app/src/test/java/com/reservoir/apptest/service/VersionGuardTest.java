package com.reservoir.apptest.service;

import com.reservoir.application.service.VersionGuard;
import com.reservoir.types.exception.BusinessException;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** D-5 回归：客户端版本与服务端当前版本不一致时拒绝，未传版本向后兼容。 */
class VersionGuardTest {

    @Test
    void shouldRejectWhenVersionMismatch() {
        assertThatThrownBy(() -> VersionGuard.check(1, 0))
                .isInstanceOf(BusinessException.class)
                .hasMessage("数据已被他人修改，请刷新后重试");
    }

    @Test
    void shouldPassWhenVersionMatches() {
        assertThatCode(() -> VersionGuard.check(2, 2)).doesNotThrowAnyException();
    }

    @Test
    void shouldPassWhenClientOmitsVersionForBackwardCompatibility() {
        assertThatCode(() -> VersionGuard.check(3, null)).doesNotThrowAnyException();
    }
}
