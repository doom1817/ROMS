package com.reservoir.api.dto;

import java.time.LocalDateTime;

/**
 * 隐患响应视图，上报人/处理人为用户 id，由前端结合用户信息展示。
 *
 * @author kdoom
 */
public record HazardResponse(
        Long id,
        Long reservoirId,
        Long reporterId,
        String hazardTitle,
        String hazardContent,
        String hazardLevel,
        String processStatus,
        Long handlerId,
        String handleResult,
        LocalDateTime reportTime,
        LocalDateTime handleTime) {
}
