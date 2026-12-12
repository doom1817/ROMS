package com.reservoir.api.dto;

import jakarta.validation.constraints.Size;

/**
 * 预警处理请求（P2）：decision 缺省按"已处理"路由，兼容旧请求体；
 * 转隐患时必须填写隐患标题（等级缺省"一般"），无需处理/已处理时 result 必填（服务层校验）。
 * 处理人由服务端取当前登录用户。
 */
public record WarningProcessRequest(
        @Size(max = 20, message = "处理方式不能超过20字")
        String decision,
        @Size(max = 500, message = "处理结果不能超过500字")
        String result,
        @Size(max = 100, message = "隐患标题不能超过100字")
        String hazardTitle,
        String hazardLevel,
        Integer version) {

    /** 兼容未传版本的旧调用方 */
    public WarningProcessRequest(String decision, String result, String hazardTitle, String hazardLevel) {
        this(decision, result, hazardTitle, hazardLevel, null);
    }
}
