package com.reservoir.api.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** 隐患复核请求：passed=true 通过并关闭，false 退回处理中。 */
public record HazardRecheckRequest(
        @NotNull(message = "复核结论不能为空") Boolean passed,
        @Size(max = 500, message = "复核意见不能超过500字")
        String result,
        Integer version) {

    /** 兼容未传版本的旧调用方 */
    public HazardRecheckRequest(Boolean passed, String result) {
        this(passed, result, null);
    }
}
