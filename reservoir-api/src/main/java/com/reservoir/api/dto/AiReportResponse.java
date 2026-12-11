package com.reservoir.api.dto;

import java.time.LocalDateTime;

/**
 * AI 运行报告响应视图，生成人为用户 id。
 *
 * @author kdoom
 */
public record AiReportResponse(
        Long id,
        Long reservoirId,
        String reportTitle,
        String reportType,
        String reportContent,
        Long generatedBy,
        LocalDateTime createTime) {
}
