package com.reservoir.infrastructure.dao.po;

import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("sys_attachment")
public class AttachmentPO {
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
}
