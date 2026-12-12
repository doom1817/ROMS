package com.reservoir.application.service;

import com.reservoir.domain.file.adapter.repository.IFileStorage;
import com.reservoir.domain.file.adapter.repository.IAttachmentRepository;
import com.reservoir.domain.file.model.entity.AttachmentEntity;
import com.reservoir.domain.inspection.adapter.repository.IHazardRepository;
import com.reservoir.domain.inspection.adapter.repository.IInspectionRepository;
import com.reservoir.domain.inspection.model.entity.HazardEntity;
import com.reservoir.domain.inspection.model.entity.InspectionEntity;
import com.reservoir.types.common.RoleCodes;
import com.reservoir.types.context.LoginUser;
import com.reservoir.types.exception.BusinessException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 通用附件应用服务：两步式上传（先传文件拿 fileId，业务保存时再绑定）。
 * 安全约束：JPG/PNG 魔数校验、5MB 上限、单条业务最多 6 张、UUID 重命名由存储层保证。
 */
@Service
public class FileAppService {

    private static final Logger log = LoggerFactory.getLogger(FileAppService.class);

    public static final Set<String> TARGET_TYPES = Set.of(
            "INSPECTION", "HAZARD", "EQUIPMENT", "MAINTENANCE");
    private static final long MAX_FILE_SIZE = 5L * 1024 * 1024;
    private static final int MAX_PER_TARGET = 6;

    private final IAttachmentRepository attachmentRepository;
    private final IFileStorage fileStorage;
    private final IInspectionRepository inspectionRepository;
    private final IHazardRepository hazardRepository;

    /** 保留双参构造，兼容既有单元测试与内部清理调用 */
    public FileAppService(IAttachmentRepository attachmentRepository, IFileStorage fileStorage) {
        this(attachmentRepository, fileStorage, null, null);
    }

    @Autowired
    public FileAppService(IAttachmentRepository attachmentRepository, IFileStorage fileStorage,
                          IInspectionRepository inspectionRepository, IHazardRepository hazardRepository) {
        this.attachmentRepository = attachmentRepository;
        this.fileStorage = fileStorage;
        this.inspectionRepository = inspectionRepository;
        this.hazardRepository = hazardRepository;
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

    /** 表单放弃或提交失败时清理孤儿图片（内部调用，不做权限校验） */
    @Transactional
    public void delete(Long id) {
        AttachmentEntity entity = attachmentRepository.findById(id)
                .orElseThrow(() -> new BusinessException(404, "附件不存在"));
        fileStorage.delete(entity.getFilePath());
        attachmentRepository.deleteById(id);
    }

    /**
     * 对外删除入口：已绑定业务记录的附件一律拒绝（须通过编辑业务记录移除）；
     * 仅 PENDING 孤儿附件允许本人或管理员删除。
     */
    @Transactional
    public void delete(Long id, LoginUser user) {
        AttachmentEntity entity = attachmentRepository.findById(id)
                .orElseThrow(() -> new BusinessException(404, "附件不存在"));
        if (!AttachmentEntity.PENDING.equals(entity.getTargetType())) {
            throw new BusinessException(409, "附件已关联业务记录，请通过编辑业务记录移除");
        }
        if (!isManager(user) && (user == null || !user.id().equals(entity.getUploaderId()))) {
            throw new BusinessException(403, "无权删除该附件");
        }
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
        // 去重后再统计：同一 id 重复出现不应重复占用名额，也不应重复绑定
        List<Long> ids = new ArrayList<>(new LinkedHashSet<>(attachmentIds));
        long existingCount = attachmentRepository.countByTarget(targetType, targetId);
        long newCount = ids.stream()
                .filter(id -> {
                    AttachmentEntity e = attachmentRepository.findById(id).orElse(null);
                    return e == null || !(targetType.equals(e.getTargetType())
                            && targetId.equals(e.getTargetId()));
                })
                .count();
        if (existingCount + newCount > MAX_PER_TARGET) {
            throw new BusinessException(400, "单条记录最多关联 6 张图片");
        }
        for (Long id : ids) {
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

    /** 对外查询入口：INSPECTOR 只能查看本人巡检/本人上报或被指派的隐患附件，越权按 404 */
    public List<AttachmentEntity> findByTarget(String targetType, Long targetId, LoginUser user) {
        if (!TARGET_TYPES.contains(targetType)) {
            throw new BusinessException(400, "附件归属类型不合法");
        }
        if (!isInspector(user)) {
            return attachmentRepository.findByTarget(targetType, targetId);
        }
        boolean visible = switch (targetType) {
            case "INSPECTION" -> inspectionRepository.findById(targetId)
                    .map(e -> user.id().equals(e.getInspectorId())).orElse(false);
            case "HAZARD" -> hazardRepository.findById(targetId)
                    .map(e -> user.id().equals(e.getReporterId())
                            || user.id().equals(e.getAssigneeId())).orElse(false);
            // 设备与维修查询接口对所有登录角色开放，附件读权限与主表保持一致
            case "EQUIPMENT", "MAINTENANCE" -> true;
            default -> false;
        };
        if (!visible) {
            throw new BusinessException(404, "附件不存在");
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

    /** 定时清理超过 24 小时仍处于 PENDING 状态的孤儿附件与磁盘文件 */
    @Scheduled(cron = "${app.upload.cleanup-cron:0 30 3 * * ?}")
    public void scheduledCleanupPending() {
        int cleaned = cleanupStalePending(Duration.ofHours(24));
        if (cleaned > 0) {
            log.info("已定时清理过期未绑定孤儿附件 {} 条", cleaned);
        }
    }

    /** 清理早于 maxAge 仍处于 PENDING 的孤儿附件，返回成功清理条数 */
    @Transactional
    public int cleanupStalePending(Duration maxAge) {
        LocalDateTime cutoff = LocalDateTime.now().minus(maxAge);
        List<AttachmentEntity> stale = attachmentRepository.findStalePending(cutoff);
        for (AttachmentEntity entity : stale) {
            fileStorage.delete(entity.getFilePath());
            attachmentRepository.deleteById(entity.getId());
        }
        return stale.size();
    }

    /** 更新图片说明。现场照片脱离说明很难判断部位与状况，故提供独立修改入口 */
    @Transactional
    public void updateCaption(Long id, String caption) {
        AttachmentEntity entity = attachmentRepository.findById(id)
                .orElseThrow(() -> new BusinessException(404, "附件不存在"));
        entity.setCaption(caption);
        attachmentRepository.save(entity);
    }

    /**
     * 对外更新说明入口：管理员放行；INSPECTOR 仅可改本人上传的 PENDING 附件，
     * 或本人有编辑权限的巡检/隐患所绑定的附件。
     */
    @Transactional
    public void updateCaption(Long id, String caption, LoginUser user) {
        AttachmentEntity entity = attachmentRepository.findById(id)
                .orElseThrow(() -> new BusinessException(404, "附件不存在"));
        if (!isManager(user)) {
            boolean allowed = false;
            if (isInspector(user)) {
                if (AttachmentEntity.PENDING.equals(entity.getTargetType())) {
                    allowed = user != null && user.id().equals(entity.getUploaderId());
                } else if ("INSPECTION".equals(entity.getTargetType())) {
                    allowed = inspectionRepository.findById(entity.getTargetId())
                            .map(e -> user.id().equals(e.getInspectorId())).orElse(false);
                } else if ("HAZARD".equals(entity.getTargetType())) {
                    allowed = hazardRepository.findById(entity.getTargetId())
                            .map(e -> user.id().equals(e.getReporterId())
                                    || user.id().equals(e.getAssigneeId())).orElse(false);
                }
            }
            if (!allowed) {
                throw new BusinessException(403, "无权修改该附件说明");
            }
        }
        entity.setCaption(caption);
        attachmentRepository.save(entity);
    }

    private boolean isManager(LoginUser user) {
        return user != null && (RoleCodes.ADMIN.equals(user.roleCode())
                || RoleCodes.MANAGER.equals(user.roleCode()));
    }

    private boolean isInspector(LoginUser user) {
        return user != null && RoleCodes.INSPECTOR.equals(user.roleCode());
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
