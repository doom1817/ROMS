package com.reservoir.api.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import java.util.List;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PastOrPresent;
import jakarta.validation.constraints.Size;

import java.time.LocalDateTime;

/**
 * 登记巡检请求；巡检人由服务端取当前登录用户，巡检时间不填默认当前时间。
 *
 * @author kdoom
 */
public record InspectionCreateRequest(
        @NotNull(message = "所属水库不能为空")
        Long reservoirId,
        @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
        @PastOrPresent(message = "巡检时间不能晚于当前时间")
        LocalDateTime inspectionTime,
        @Size(max = 500, message = "巡检内容不能超过500字")
        String inspectionContent,
        @Size(max = 500, message = "巡检结果不能超过500字")
        String inspectionResult,
        String status,
        @Size(max = 255, message = "附件地址不能超过255字")
        String attachmentUrl,
        List<Long> attachmentIds,
        /** 检查项明细；提交后主状态一律由检查项推导，status 仅用于校验不矛盾 */
        List<InspectionItemRequest> items) {
}
