package com.reservoir.api.dto;

import jakarta.validation.constraints.Size;

/**
 * 处置隐患请求；处理人由服务端取当前登录用户。
 * 目标状态不填默认"已处理"，只允许"处理中/已处理"；
 * 目标状态为"已处理"时处理结果必填。
 *
 * @author kdoom
 */
public record HazardProcessRequest(
        String processStatus,
        @Size(max = 500, message = "处理结果不能超过500字")
        String result,
        Integer version) {

    /** 兼容未传版本的旧调用方 */
    public HazardProcessRequest(String processStatus, String result) {
        this(processStatus, result, null);
    }
}
