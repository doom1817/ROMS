package com.reservoir.api.dto;

import java.time.LocalDateTime;

/** 附件展示信息。available=false 表示磁盘文件已丢失，前端应显示"图片失效"而不是空白。 */
public record AttachmentResponse(
        Long id,
        String url,
        String fileName,
        String caption,
        String mimeType,
        Long fileSize,
        LocalDateTime uploadTime,
        boolean available) {
}
