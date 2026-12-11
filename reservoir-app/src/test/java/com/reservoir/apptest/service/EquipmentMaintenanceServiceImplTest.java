package com.reservoir.apptest.service;

import com.reservoir.api.dto.EquipmentMaintenanceCreateRequest;
import com.reservoir.application.service.EquipmentMaintenanceAppService;
import com.reservoir.application.service.FileAppService;
import com.reservoir.domain.equipment.adapter.repository.IEquipmentRepository;
import com.reservoir.domain.equipment.model.entity.EquipmentEntity;
import com.reservoir.domain.equipment.model.entity.MaintenanceEntity;
import com.reservoir.types.exception.BusinessException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 设备维修记录单元测试：最近维护日期的联动决策（仅在更晚时更新）、
 * 设备存在性与记录归属校验。
 */
@ExtendWith(MockitoExtension.class)
class EquipmentMaintenanceServiceImplTest {

    @Mock
    IEquipmentRepository equipmentRepository;
    @Mock
    FileAppService fileAppService;

    private EquipmentMaintenanceAppService service;

    @BeforeEach
    void setUp() {
        service = new EquipmentMaintenanceAppService(equipmentRepository, fileAppService);
        lenient().when(equipmentRepository.saveMaintenance(any(MaintenanceEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
    }

    private EquipmentEntity equipment(Long id, LocalDate lastMaintenanceDate) {
        EquipmentEntity info = new EquipmentEntity();
        info.setId(id);
        info.setEquipmentName("测试闸门");
        info.setLastMaintenanceDate(lastMaintenanceDate);
        return info;
    }

    private EquipmentMaintenanceCreateRequest request(String time) {
        return new EquipmentMaintenanceCreateRequest(LocalDateTime.parse(time), "更换齿轮", "张工", null, null, null);
    }

    @Test
    void shouldSyncLastMaintenanceDateWhenEquipmentHasNone() {
        when(equipmentRepository.findById(1L)).thenReturn(Optional.of(equipment(1L, null)));
        service.create(1L, request("2026-09-17T10:00:00"));
        verify(equipmentRepository).save(any(EquipmentEntity.class));
    }

    @Test
    void shouldSyncLastMaintenanceDateWhenNewerThanExisting() {
        when(equipmentRepository.findById(1L))
                .thenReturn(Optional.of(equipment(1L, LocalDate.of(2026, 9, 10))));
        service.create(1L, request("2026-09-17T10:00:00"));
        verify(equipmentRepository).save(any(EquipmentEntity.class));
    }

    @Test
    void shouldNotOverwriteWithOlderMaintenanceDate() {
        when(equipmentRepository.findById(1L))
                .thenReturn(Optional.of(equipment(1L, LocalDate.of(2026, 9, 20))));
        service.create(1L, request("2026-09-17T10:00:00"));
        verify(equipmentRepository, never()).save(any(EquipmentEntity.class));
    }

    @Test
    void shouldRejectCreateWhenEquipmentMissing() {
        when(equipmentRepository.findById(999999L)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.create(999999L, request("2026-09-17T10:00:00")))
                .isInstanceOf(BusinessException.class)
                .hasMessage("设备不存在")
                .extracting("code")
                .isEqualTo(404);
    }

    @Test
    void shouldRejectDeleteWhenRecordBelongsToAnotherEquipment() {
        when(equipmentRepository.findById(2L)).thenReturn(Optional.of(equipment(2L, null)));
        MaintenanceEntity record = new MaintenanceEntity();
        record.setId(5L);
        record.setEquipmentId(1L);
        when(equipmentRepository.findMaintenanceById(5L)).thenReturn(Optional.of(record));
        assertThatThrownBy(() -> service.delete(2L, 5L))
                .isInstanceOf(BusinessException.class)
                .hasMessage("维修记录不存在")
                .extracting("code")
                .isEqualTo(404);
        verify(equipmentRepository, never()).deleteMaintenanceById(any(Long.class));
    }

    @Test
    void shouldDeleteOwnRecord() {
        when(equipmentRepository.findById(1L)).thenReturn(Optional.of(equipment(1L, null)));
        MaintenanceEntity record = new MaintenanceEntity();
        record.setId(5L);
        record.setEquipmentId(1L);
        when(equipmentRepository.findMaintenanceById(5L)).thenReturn(Optional.of(record));
        service.delete(1L, 5L);
        verify(equipmentRepository).deleteMaintenanceById(5L);
    }
}
