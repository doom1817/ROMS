package com.reservoir.application.service;

import com.reservoir.domain.file.adapter.repository.IFileStorage;
import com.reservoir.domain.file.adapter.repository.IAttachmentRepository;
import com.reservoir.domain.file.model.entity.AttachmentEntity;
import com.reservoir.types.exception.BusinessException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Set;

/**
 * 通用附件应用服务：两步式上传（先传文件拿 fileId，业务保存时再绑定）。
 * 安全约束：JPG/PNG 魔数校验、5MB 上限、单条业务最多 6 张、UUID 重命名由存储层保证。
 */
@Service
public class FileAppService {

    public static final Set<String> TARGET_TYPES = Set.of(
            "INSPECTION", "HAZARD", "EQUIPMENT", "MAINTENANCE");
    private static final long MAX_FILE_SIZE = 5L * 1024 * 1024;
    private static final int MAX_PER_TARGET = 6;

    private final IAttachmentRepository attachmentRepository;
    private final IFileStorage fileStorage;

    public FileAppService(IAttachmentRepository attachmentRepository, IFileStorage fileStorage) {
        this.attachmentRepository = attachmentRepository;
        this.fileStorage = fileStorage;
    }

    public AttachmentEntity upload(byte[] content, String originalName,
                                   String contentType, Long uploaderId) {
        if (content == null || content.length == 0) {
            throw new BusinessException(400, "文件内容为空");
        }
        if (content.length > MAX_FILE_SIZE) {
            throw new BusinessException(400, "单张图片压缩后不能超过 5MB");
        }
        String extension = resolveExtension(content, contentType);
        String safeName = originalName == null || originalName.isBlank()
                ? "image." + extension
                : originalName.replaceAll("[/\\\\]", "_");
        if (safeName.length() > 200) {
            safeName = safeName.substring(safeName.length() - 200);
        }

        String url = fileStorage.save(content, extension);
        AttachmentEntity entity = new AttachmentEntity();
        entity.setFileName(safeName);
        entity.setFilePath(url);
        entity.setFileSize((long) content.length);
        entity.setMimeType("image/" + extension);
        entity.setUploaderId(uploaderId);
        return attachmentRepository.save(entity);
    }

    /** 表单放弃或提交失败时清理孤儿图片 */
    @Transactional
    public void delete(Long id) {
        AttachmentEntity entity = attachmentRepository.findById(id)
                .orElseThrow(() -> new BusinessException(404, "附件不存在"));
        fileStorage.delete(entity.getFilePath());
        attachmentRepository.deleteById(id);
    }

    /** 业务记录保存后回填关联；已被其他记录绑定的附件拒绝复用 */
    @Transactional
    public void bind(String targetType, Long targetId, List<Long> attachmentIds) {
        if (attachmentIds == null || attachmentIds.isEmpty()) {
            return;
        }
        if (!TARGET_TYPES.contains(targetType)) {
            throw new BusinessException(400, "附件归属类型不合法");
        }
        if (attachmentRepository.countByTarget(targetType, targetId) + attachmentIds.size()
                > MAX_PER_TARGET) {
            throw new BusinessException(400, "单条记录最多关联 6 张图片");
        }
        for (Long id : attachmentIds) {
            AttachmentEntity entity = attachmentRepository.findById(id)
                    .orElseThrow(() -> new BusinessException(404, "附件不存在"));
            if (!AttachmentEntity.PENDING.equals(entity.getTargetType())
                    && !(targetType.equals(entity.getTargetType())
                    && targetId.equals(entity.getTargetId()))) {
                throw new BusinessException(409, "附件已被其他记录使用");
            }
            entity.setTargetType(targetType);
            entity.setTargetId(targetId);
            attachmentRepository.save(entity);
        }
    }

    /** 编辑表单提交完整列表时调用：先删掉不再引用的附件，再绑定新的 */
    @Transactional
    public void replaceBind(String targetType, Long targetId, List<Long> attachmentIds) {
        List<Long> keep = attachmentIds == null ? List.of() : attachmentIds;
        for (AttachmentEntity entity : attachmentRepository.findByTarget(targetType, targetId)) {
            if (!keep.contains(entity.getId())) {
                fileStorage.delete(entity.getFilePath());
                attachmentRepository.deleteById(entity.getId());
            }
        }
        bind(targetType, targetId, keep);
    }

    public List<AttachmentEntity> findByTarget(String targetType, Long targetId) {
        if (!TARGET_TYPES.contains(targetType)) {
            throw new BusinessException(400, "附件归属类型不合法");
        }
        return attachmentRepository.findByTarget(targetType, targetId);
    }

    /** 物理删除业务记录时同事务清理附件行与磁盘文件 */
    @Transactional
    public void deleteByTarget(String targetType, Long targetId) {
        for (AttachmentEntity entity : attachmentRepository.findByTarget(targetType, targetId)) {
            fileStorage.delete(entity.getFilePath());
        }
        attachmentRepository.deleteByTarget(targetType, targetId);
    }

    /** 更新图片说明。现场照片脱离说明很难判断部位与状况，故提供独立修改入口 */
    @Transactional
    public void updateCaption(Long id, String caption) {
        AttachmentEntity entity = attachmentRepository.findById(id)
                .orElseThrow(() -> new BusinessException(404, "附件不存在"));
        entity.setCaption(caption);
        attachmentRepository.save(entity);
    }

    /** 按文件头魔数判定真实格式，不信任扩展名或 Content-Type */
    private String resolveExtension(byte[] c, String contentType) {
        boolean jpeg = c.length >= 3 && (c[0] & 0xff) == 0xFF
                && (c[1] & 0xff) == 0xD8 && (c[2] & 0xff) == 0xFF;
        boolean png = c.length >= 8 && (c[0] & 0xff) == 0x89
                && (c[1] & 0xff) == 0x50 && (c[2] & 0xff) == 0x4E
                && (c[3] & 0xff) == 0x47;
        if (jpeg && (contentType == null || contentType.startsWith("image/jpeg"))) {
            return "jpg";
        }
        if (png && (contentType == null || contentType.startsWith("image/png"))) {
            return "png";
        }
        throw new BusinessException(400, "仅支持 JPG / PNG 格式图片");
    }
}
