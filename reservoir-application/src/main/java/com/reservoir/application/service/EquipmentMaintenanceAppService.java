package com.reservoir.application.service;

import com.reservoir.api.dto.EquipmentMaintenanceCreateRequest;
import com.reservoir.domain.equipment.adapter.repository.IEquipmentRepository;
import com.reservoir.domain.equipment.model.entity.EquipmentEntity;
import com.reservoir.domain.equipment.model.entity.MaintenanceEntity;
import com.reservoir.types.common.PageResult;
import com.reservoir.types.context.OperationLogContext;
import com.reservoir.types.exception.BusinessException;
import com.reservoir.types.annotations.OperationLog;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 设备维修记录应用服务（设备子资源）。
 * 登记在单事务内完成"写维修记录 + 同步设备最近维护日期"，且仅在本次更晚时覆盖，
 * 防止补录旧记录把新值冲掉。删除时校验记录归属，跨设备的 id 按不存在处理。
 */
@Service
public class EquipmentMaintenanceAppService {

    private final IEquipmentRepository equipmentRepository;
    private final FileAppService fileAppService;

    public EquipmentMaintenanceAppService(IEquipmentRepository equipmentRepository,
                                          FileAppService fileAppService) {
        this.equipmentRepository = equipmentRepository;
        this.fileAppService = fileAppService;
    }

    public PageResult<MaintenanceEntity> page(Long equipmentId, long current, long size) {
        requireEquipment(equipmentId);
        int offset = (int) Math.max(0, (current - 1) * size);
        List<MaintenanceEntity> records = equipmentRepository.findMaintenancePage(
                equipmentId, offset, (int) size);
        long total = equipmentRepository.countMaintenances(equipmentId);
        return new PageResult<>(records, total, current, size);
    }

    @Transactional
    @OperationLog(module = "维修", action = "登记", targetType = "MAINTENANCE", targetIdSpel = "#result.id")
    public MaintenanceEntity create(Long equipmentId, EquipmentMaintenanceCreateRequest request) {
        EquipmentEntity equipment = requireEquipment(equipmentId);
        LocalDateTime maintenanceTime = request.maintenanceTime() != null
                ? request.maintenanceTime() : LocalDateTime.now();

        MaintenanceEntity record = new MaintenanceEntity();
        record.setEquipmentId(equipmentId);
        record.setMaintenanceTime(maintenanceTime);
        record.setMaintenanceContent(request.maintenanceContent());
        record.setMaintenancePerson(request.maintenancePerson());
        record.setMaintenanceCost(request.maintenanceCost());
        record.setRemark(request.remark());
        MaintenanceEntity saved = equipmentRepository.saveMaintenance(record);
        fileAppService.bind("MAINTENANCE", saved.getId(), request.attachmentIds());

        syncLastMaintenanceDate(equipment, maintenanceTime.toLocalDate());
        OperationLogContext.append("设备「" + equipment.getEquipmentName() + "」登记维修，时间 "
                + maintenanceTime.toLocalDate());
        return saved;
    }

    @Transactional
    @OperationLog(module = "维修", action = "删除", targetType = "MAINTENANCE", targetIdParam = "id")
    public void delete(Long equipmentId, Long id) {
        requireEquipment(equipmentId);
        MaintenanceEntity record = equipmentRepository.findMaintenanceById(id)
                .orElseThrow(() -> new BusinessException(404, "维修记录不存在"));
        if (!equipmentId.equals(record.getEquipmentId())) {
            throw new BusinessException(404, "维修记录不存在");
        }
        fileAppService.deleteByTarget("MAINTENANCE", id);
        equipmentRepository.deleteMaintenanceById(id);
        OperationLogContext.append("已删除维修记录 #" + id + "（设备 #" + equipmentId + "）");
    }

    /** 最近维护日期始终取最新一次维修日期，仅在本次更晚时更新 */
    private void syncLastMaintenanceDate(EquipmentEntity equipment, LocalDate maintenanceDate) {
        if (equipment.getLastMaintenanceDate() != null
                && !maintenanceDate.isAfter(equipment.getLastMaintenanceDate())) {
            return;
        }
        equipment.setLastMaintenanceDate(maintenanceDate);
        equipmentRepository.save(equipment);
    }

    private EquipmentEntity requireEquipment(Long equipmentId) {
        return equipmentRepository.findById(equipmentId)
                .orElseThrow(() -> new BusinessException(404, "设备不存在"));
    }
}
