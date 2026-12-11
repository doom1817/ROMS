package com.reservoir.infrastructure.file;

import com.reservoir.domain.file.adapter.repository.IFileStorage;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.UUID;

/**
 * 本地磁盘文件存储。文件名用 UUID 重命名，杜绝路径穿越与原文件名冲突。
 * URL 固定为 /uploads/{uuid}.{ext}，与 WebMvcConfig 的静态资源映射对应。
 */
@Component
public class LocalFileStorage implements IFileStorage {

    private final Path directory;

    public LocalFileStorage(@Value("${app.upload.dir:uploads}") String uploadDir) {
        this.directory = Paths.get(uploadDir).toAbsolutePath().normalize();
    }

    @Override
    public String save(byte[] content, String extension) {
        String fileName = UUID.randomUUID().toString().replace("-", "") + "." + extension;
        try {
            Files.createDirectories(directory);
            Files.write(directory.resolve(fileName), content);
        } catch (IOException e) {
            throw new IllegalStateException("文件写入失败", e);
        }
        return "/uploads/" + fileName;
    }

    @Override
    public void delete(String url) {
        if (url == null || !url.startsWith("/uploads/")) {
            return;
        }
        try {
            Files.deleteIfExists(directory.resolve(url.substring("/uploads/".length())));
        } catch (IOException ignored) {
            // 删除失败不影响业务记录删除；孤儿文件可由运维清理
        }
    }

    @Override
    public boolean exists(String url) {
        if (url == null || !url.startsWith("/uploads/")) {
            return false;
        }
        return Files.exists(directory.resolve(url.substring("/uploads/".length())));
    }
}
