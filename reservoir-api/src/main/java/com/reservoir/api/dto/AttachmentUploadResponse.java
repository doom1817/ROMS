package com.reservoir.api.dto;

import java.time.LocalDateTime;

/** 上传成功响应。前端先拿 fileId 放进表单，业务保存时随 attachmentIds 一起提交。 */
public record AttachmentUploadResponse(Long fileId, String url) {
}
