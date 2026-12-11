package com.reservoir.api.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** 责任人提交处理结果请求。 */
public record HazardSubmitRequest(
        @NotBlank(message = "处理结果不能为空")
        @Size(max = 500, message = "处理结果不能超过500字")
        String result) {
}
