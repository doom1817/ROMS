package com.reservoir.api.dto;

import jakarta.validation.constraints.NotBlank;
import java.util.List;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * 上报隐患请求；上报人由服务端取当前登录用户，上报时间取服务器当前时间，
 * 隐患等级默认"一般"，上报后初始状态固定为"待处理"。
 *
 * @author kdoom
 */
public record HazardCreateRequest(
        @NotNull(message = "所属水库不能为空")
        Long reservoirId,
        @NotBlank(message = "隐患标题不能为空")
        @Size(max = 100, message = "隐患标题不能超过100字")
        String hazardTitle,
        @Size(max = 500, message = "隐患内容不能超过500字")
        String hazardContent,
        String hazardLevel,
        @Size(max = 200, message = "隐患位置不能超过200字")
        String location,
        List<Long> attachmentIds,
        Long inspectionId) {

    /** 兼容未传来源巡检 ID 的旧调用方 */
    public HazardCreateRequest(Long reservoirId, String hazardTitle, String hazardContent,
                               String hazardLevel, String location, List<Long> attachmentIds) {
        this(reservoirId, hazardTitle, hazardContent, hazardLevel, location, attachmentIds, null);
    }
}
