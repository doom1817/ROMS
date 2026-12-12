package com.reservoir.infrastructure.adapter.repository;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.reservoir.domain.file.adapter.repository.IAttachmentRepository;
import com.reservoir.domain.file.model.entity.AttachmentEntity;
import com.reservoir.infrastructure.dao.mapper.AttachmentMapper;
import com.reservoir.infrastructure.dao.po.AttachmentPO;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

@Repository
public class AttachmentRepositoryImpl implements IAttachmentRepository {

    private final AttachmentMapper mapper;

    public AttachmentRepositoryImpl(AttachmentMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public Optional<AttachmentEntity> findById(Long id) {
        return Optional.ofNullable(mapper.selectById(id)).map(this::toEntity);
    }

    @Override
    public List<AttachmentEntity> findByTarget(String targetType, Long targetId) {
        return mapper.selectList(new LambdaQueryWrapper<AttachmentPO>()
                        .eq(AttachmentPO::getTargetType, targetType)
                        .eq(AttachmentPO::getTargetId, targetId)
                        .orderByAsc(AttachmentPO::getUploadTime)
                        .orderByAsc(AttachmentPO::getId))
                .stream().map(this::toEntity).toList();
    }

    @Override
    public AttachmentEntity save(AttachmentEntity entity) {
        AttachmentPO po = toPO(entity);
        if (po.getId() == null) {
            mapper.insert(po);
        } else {
            mapper.updateById(po);
        }
        entity.setId(po.getId());
        return entity;
    }

    @Override
    public void deleteById(Long id) {
        mapper.deleteById(id);
    }

    @Override
    public int deleteByTarget(String targetType, Long targetId) {
        return mapper.delete(new LambdaQueryWrapper<AttachmentPO>()
                .eq(AttachmentPO::getTargetType, targetType)
                .eq(AttachmentPO::getTargetId, targetId));
    }

    @Override
    public long countByTarget(String targetType, Long targetId) {
        return mapper.selectCount(new LambdaQueryWrapper<AttachmentPO>()
                .eq(AttachmentPO::getTargetType, targetType)
                .eq(AttachmentPO::getTargetId, targetId));
    }

    @Override
    public List<AttachmentEntity> findStalePending(LocalDateTime before) {
        return mapper.selectList(new LambdaQueryWrapper<AttachmentPO>()
                        .eq(AttachmentPO::getTargetType, AttachmentEntity.PENDING)
                        .lt(AttachmentPO::getUploadTime, before))
                .stream().map(this::toEntity).toList();
    }

    private AttachmentEntity toEntity(AttachmentPO p) {
        AttachmentEntity e = new AttachmentEntity();
        e.setId(p.getId());
        e.setTargetType(p.getTargetType());
        e.setTargetId(p.getTargetId());
        e.setFileName(p.getFileName());
        e.setFilePath(p.getFilePath());
        e.setFileSize(p.getFileSize());
        e.setMimeType(p.getMimeType());
        e.setCaption(p.getCaption());
        e.setUploaderId(p.getUploaderId());
        e.setUploadTime(p.getUploadTime());
        return e;
    }

    private AttachmentPO toPO(AttachmentEntity e) {
        AttachmentPO p = new AttachmentPO();
        p.setId(e.getId());
        p.setTargetType(e.getTargetType());
        p.setTargetId(e.getTargetId());
        p.setFileName(e.getFileName());
        p.setFilePath(e.getFilePath());
        p.setFileSize(e.getFileSize());
        p.setMimeType(e.getMimeType());
        p.setCaption(e.getCaption());
        p.setUploaderId(e.getUploaderId());
        p.setUploadTime(e.getUploadTime());
        return p;
    }
}
