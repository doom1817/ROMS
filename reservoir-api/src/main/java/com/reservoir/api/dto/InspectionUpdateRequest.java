package com.reservoir.api.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import java.util.List;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PastOrPresent;
import jakarta.validation.constraints.Size;

import java.time.LocalDateTime;

/**
 * 修改巡检请求；不改变原巡检人与巡检状态来源，未提供的字段保持原值。
 *
 * @author kdoom
 */
public record InspectionUpdateRequest(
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
        /** 检查项明细，整体替换旧明细；为 null 表示本次不改检查项 */
        List<InspectionItemRequest> items,
        /** 乐观锁版本；不传则按服务端最新版本处理（向后兼容） */
        Integer version) {

    /** 兼容未传版本的旧调用方 */
    public InspectionUpdateRequest(Long reservoirId, LocalDateTime inspectionTime,
                                   String inspectionContent, String inspectionResult, String status,
                                   String attachmentUrl, List<Long> attachmentIds,
                                   List<InspectionItemRequest> items) {
        this(reservoirId, inspectionTime, inspectionContent, inspectionResult, status,
                attachmentUrl, attachmentIds, items, null);
    }
}
