package com.reservoir.apptest.service;

import com.reservoir.application.service.FileAppService;
import com.reservoir.domain.file.adapter.repository.IFileStorage;
import com.reservoir.domain.file.adapter.repository.IAttachmentRepository;
import com.reservoir.domain.file.model.entity.AttachmentEntity;
import com.reservoir.types.exception.BusinessException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 附件服务单元测试：魔数校验、大小上限、绑定冲突与磁盘清理。 */
@ExtendWith(MockitoExtension.class)
class FileAppServiceTest {

    @Mock
    IAttachmentRepository repository;
    @Mock
    IFileStorage storage;

    private FileAppService service;

    @BeforeEach
    void setUp() {
        service = new FileAppService(repository, storage);
    }

    @Test
    void shouldRejectFakeContentTypeByMagicNumber() {
        byte[] pngHeader = new byte[]{(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A};
        assertThatThrownBy(() -> service.upload(pngHeader, "a.jpg", "image/jpeg", 1L))
                .isInstanceOf(BusinessException.class)
                .hasMessage("仅支持 JPG / PNG 格式图片");
    }

    @Test
    void shouldRejectOversizedFile() {
        byte[] huge = new byte[5 * 1024 * 1024 + 1];
        huge[0] = (byte) 0xFF;
        huge[1] = (byte) 0xD8;
        huge[2] = (byte) 0xFF;
        assertThatThrownBy(() -> service.upload(huge, "a.jpg", "image/jpeg", 1L))
                .isInstanceOf(BusinessException.class)
                .hasMessage("单张图片压缩后不能超过 5MB");
    }

    @Test
    void shouldRejectMoreThanSixAttachments() {
        when(repository.countByTarget("HAZARD", 9L)).thenReturn(6L);
        assertThatThrownBy(() -> service.bind("HAZARD", 9L, List.of(1L)))
                .isInstanceOf(BusinessException.class)
                .hasMessage("单条记录最多关联 6 张图片");
    }

    @Test
    void shouldRejectAttachmentBoundToAnotherRecord() {
        AttachmentEntity occupied = new AttachmentEntity();
        occupied.setId(1L);
        occupied.setTargetType("INSPECTION");
        occupied.setTargetId(3L);
        when(repository.findById(1L)).thenReturn(Optional.of(occupied));
        assertThatThrownBy(() -> service.bind("HAZARD", 9L, List.of(1L)))
                .isInstanceOf(BusinessException.class)
                .hasMessage("附件已被其他记录使用");
    }

    @Test
    void shouldCleanDiskWhenDeletingTarget() {
        AttachmentEntity a = new AttachmentEntity();
        a.setId(1L);
        a.setFilePath("/uploads/a.jpg");
        AttachmentEntity b = new AttachmentEntity();
        b.setId(2L);
        b.setFilePath("/uploads/b.png");
        when(repository.findByTarget("INSPECTION", 3L)).thenReturn(List.of(a, b));

        service.deleteByTarget("INSPECTION", 3L);

        verify(storage).delete("/uploads/a.jpg");
        verify(storage).delete("/uploads/b.png");
        verify(repository).deleteByTarget("INSPECTION", 3L);
    }

    @Test
    void shouldCleanStalePendingAttachmentsAndDiskFiles() {
        AttachmentEntity stale = new AttachmentEntity();
        stale.setId(11L);
        stale.setTargetType(AttachmentEntity.PENDING);
        stale.setFilePath("/uploads/orphan.png");
        when(repository.findStalePending(any(LocalDateTime.class))).thenReturn(List.of(stale));

        int cleaned = service.cleanupStalePending(Duration.ofHours(24));

        assertThat(cleaned).isEqualTo(1);
        verify(storage).delete("/uploads/orphan.png");
        verify(repository).deleteById(11L);
    }
}
