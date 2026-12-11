package com.reservoir.domain.file.model.entity;

import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;

/**
 * 通用附件领域实体。target_type = PENDING 表示尚未绑定业务记录（两步式上传的中间态）。
 */
@Getter
@Setter
public class AttachmentEntity {

    public static final String PENDING = "PENDING";

    private Long id;
    private String targetType;
    private Long targetId;
    private String fileName;
    private String filePath;
    private Long fileSize;
    private String mimeType;
    private String caption;
    private Long uploaderId;
    private LocalDateTime uploadTime;

    public AttachmentEntity() {
        this.targetType = PENDING;
        this.targetId = 0L;
        this.uploadTime = LocalDateTime.now();
    }
}
