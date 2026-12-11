package com.reservoir.api.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 预警处理请求，处理人由服务端取当前登录用户。
 *
 * @author kdoom
 */
public record WarningProcessRequest(
        @NotBlank(message = "处理结果不能为空")
        @Size(max = 500, message = "处理结果不能超过500字")
        String result) {
}
