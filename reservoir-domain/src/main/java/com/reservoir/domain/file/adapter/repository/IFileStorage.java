package com.reservoir.domain.file.adapter.repository;

/**
 * 文件存储端口。领域与应用层只认这个接口，本地磁盘 / 对象存储可替换实现。
 */
public interface IFileStorage {

    /** 保存文件并返回可公开访问的 URL（形如 /uploads/{uuid}.jpg） */
    String save(byte[] content, String extension);

    /** 按 URL 删除物理文件；文件不存在时静默返回，不抛异常 */
    void delete(String url);

    /** 磁盘文件是否仍存在（附件行有余、文件被手工删除时用于优雅降级） */
    boolean exists(String url);
}
