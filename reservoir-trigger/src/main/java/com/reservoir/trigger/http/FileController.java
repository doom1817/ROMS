package com.reservoir.trigger.http;

import com.reservoir.api.dto.AttachmentResponse;
import com.reservoir.api.dto.AttachmentUploadResponse;
import com.reservoir.api.dto.CaptionRequest;
import com.reservoir.application.service.FileAppService;
import com.reservoir.domain.file.adapter.repository.IFileStorage;
import com.reservoir.domain.file.model.entity.AttachmentEntity;
import com.reservoir.trigger.interceptor.AuthInterceptor;
import com.reservoir.types.common.ApiResponse;
import com.reservoir.types.context.LoginUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.List;

/**
 * 通用附件接口：两步式上传。前端先传图拿 fileId，业务保存时把 fileId 放进 attachmentIds。
 */
@Tag(name = "通用附件")
@RestController
@RequestMapping("/files")
public class FileController {

    private final FileAppService fileAppService;
    private final IFileStorage fileStorage;

    public FileController(FileAppService fileAppService, IFileStorage fileStorage) {
        this.fileAppService = fileAppService;
        this.fileStorage = fileStorage;
    }

    @Operation(summary = "上传图片", description = "JPG/PNG，压缩后不超过 5MB；返回 fileId 与 /uploads/ 路径")
    @PostMapping("/upload")
    public ApiResponse<AttachmentUploadResponse> upload(
            @RequestPart("file") MultipartFile file,
            @RequestAttribute(AuthInterceptor.ATTR_LOGIN_USER) LoginUser user) throws IOException {
        AttachmentEntity entity = fileAppService.upload(
                file.getBytes(), file.getOriginalFilename(), file.getContentType(), user.id());
        return ApiResponse.success(new AttachmentUploadResponse(entity.getId(), entity.getFilePath()));
    }

    @Operation(summary = "更新图片说明", description = "说明写这张图拍的是什么，例如大坝背水坡左侧裂缝")
    @org.springframework.web.bind.annotation.PutMapping("/{id}/caption")
    public ApiResponse<Void> caption(@PathVariable Long id,
                                     @org.springframework.web.bind.annotation.RequestBody CaptionRequest request,
                                     @RequestAttribute(AuthInterceptor.ATTR_LOGIN_USER) LoginUser user) {
        fileAppService.updateCaption(id, request.caption(), user);
        return ApiResponse.success(null);
    }

    @Operation(summary = "删除未绑定图片", description = "表单放弃或提交失败时清理孤儿图片")
    @DeleteMapping("/{id}")
    public ApiResponse<Void> delete(@PathVariable Long id,
                                    @RequestAttribute(AuthInterceptor.ATTR_LOGIN_USER) LoginUser user) {
        fileAppService.delete(id, user);
        return ApiResponse.success(null);
    }

    @Operation(summary = "查询业务记录的附件", description = "targetType 取值 INSPECTION/HAZARD/EQUIPMENT/MAINTENANCE")
    @GetMapping
    public ApiResponse<List<AttachmentResponse>> list(
            @RequestParam String targetType, @RequestParam Long targetId,
            @RequestAttribute(AuthInterceptor.ATTR_LOGIN_USER) LoginUser user) {
        List<AttachmentResponse> result = fileAppService.findByTarget(targetType, targetId, user).stream()
                .map(e -> new AttachmentResponse(e.getId(), e.getFilePath(), e.getFileName(),
                        e.getCaption(), e.getMimeType(), e.getFileSize(), e.getUploadTime(),
                        fileStorage.exists(e.getFilePath())))
                .toList();
        return ApiResponse.success(result);
    }
}
