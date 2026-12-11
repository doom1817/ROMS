package com.reservoir.apptest.service;

import com.reservoir.api.dto.HazardProcessRequest;
import com.reservoir.application.service.HazardAppService;
import com.reservoir.application.service.FileAppService;
import com.reservoir.domain.inspection.adapter.repository.IHazardRepository;
import com.reservoir.domain.inspection.model.entity.HazardEntity;
import com.reservoir.domain.reservoir.adapter.repository.IReservoirRepository;
import com.reservoir.types.context.LoginUser;
import com.reservoir.types.exception.BusinessException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 隐患处置状态流转单元测试（应用服务 + 仓储 mock）：
 * 流转矩阵、409 幂等保护、必填校验与处理人记录。
 */
@ExtendWith(MockitoExtension.class)
class HazardServiceImplTest {

    @Mock
    IHazardRepository hazardRepository;
    @Mock
    IReservoirRepository reservoirRepository;
    @Mock
    FileAppService fileAppService;

    private HazardAppService service;
    private final LoginUser manager = new LoginUser(7L, "mgr", "水库管理员", "MANAGER");

    @BeforeEach
    void setUp() {
        service = new HazardAppService(hazardRepository, reservoirRepository, fileAppService);
    }

    private HazardEntity hazard(String processStatus) {
        HazardEntity record = new HazardEntity();
        record.setId(1L);
        record.setProcessStatus(processStatus);
        return record;
    }

    @Test
    void shouldReturn409WhenProcessProcessedHazard() {
        when(hazardRepository.findById(1L)).thenReturn(Optional.of(hazard("已处理")));
        assertThatThrownBy(() -> service.process(1L, new HazardProcessRequest("已处理", "再次处理"), manager))
                .isInstanceOf(BusinessException.class)
                .hasMessage("隐患已处理，请勿重复处理")
                .extracting("code")
                .isEqualTo(409);
        verify(hazardRepository, never()).save(any());
    }

    @Test
    void shouldRejectRepeatOfProcessingStatusAndInvalidTarget() {
        when(hazardRepository.findById(1L)).thenReturn(Optional.of(hazard("处理中")));
        assertThatThrownBy(() -> service.process(1L, new HazardProcessRequest("处理中", "继续处理"), manager))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("非法状态流转")
                .extracting("code")
                .isEqualTo(400);
        assertThatThrownBy(() -> service.process(1L, new HazardProcessRequest("待处理", "回退"), manager))
                .isInstanceOf(BusinessException.class)
                .hasMessage("处理状态只允许：处理中、已处理");
        verify(hazardRepository, never()).save(any());
    }

    @Test
    void shouldRequireResultWhenCompleting() {
        when(hazardRepository.findById(1L)).thenReturn(Optional.of(hazard("待处理")));
        assertThatThrownBy(() -> service.process(1L, new HazardProcessRequest("已处理", " "), manager))
                .isInstanceOf(BusinessException.class)
                .hasMessage("处理结果不能为空")
                .extracting("code")
                .isEqualTo(400);
        verify(hazardRepository, never()).save(any());
    }

    @Test
    void shouldCompleteFromPendingDirectlyAndRecordHandlerAndTime() {
        when(hazardRepository.findById(1L)).thenReturn(Optional.of(hazard("待处理")));
        service.process(1L, new HazardProcessRequest("已处理", "已完成加固"), manager);
        ArgumentCaptor<HazardEntity> captor = ArgumentCaptor.forClass(HazardEntity.class);
        verify(hazardRepository).save(captor.capture());
        HazardEntity saved = captor.getValue();
        assertThat(saved.getProcessStatus()).isEqualTo("已处理");
        assertThat(saved.getHandlerId()).isEqualTo(7L);
        assertThat(saved.getHandleResult()).isEqualTo("已完成加固");
        assertThat(saved.getHandleTime()).isNotNull();
    }

    @Test
    void shouldMoveToProcessingWithoutResultButKeepNoHandleTime() {
        when(hazardRepository.findById(1L)).thenReturn(Optional.of(hazard("待处理")));
        service.process(1L, new HazardProcessRequest("处理中", null), manager);
        ArgumentCaptor<HazardEntity> captor = ArgumentCaptor.forClass(HazardEntity.class);
        verify(hazardRepository).save(captor.capture());
        HazardEntity saved = captor.getValue();
        assertThat(saved.getProcessStatus()).isEqualTo("处理中");
        assertThat(saved.getHandlerId()).isEqualTo(7L);
        assertThat(saved.getHandleTime()).isNull();
    }
}
