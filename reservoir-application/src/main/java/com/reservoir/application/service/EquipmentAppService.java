package com.reservoir.application.service;

import com.reservoir.api.dto.EquipmentCreateRequest;
import com.reservoir.api.dto.EquipmentUpdateRequest;
import com.reservoir.domain.equipment.adapter.repository.IEquipmentRepository;
import com.reservoir.domain.equipment.model.entity.EquipmentEntity;
import com.reservoir.domain.reservoir.adapter.repository.IReservoirRepository;
import com.reservoir.types.common.PageResult;
import com.reservoir.types.context.OperationLogContext;
import com.reservoir.types.enums.DictEnums;
import com.reservoir.types.exception.BusinessException;
import com.reservoir.types.annotations.OperationLog;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Set;

/**
 * 设备台账应用服务：按水库/类型/状态过滤，状态四值任意流转。
 * 存在维修记录时禁止删除设备（409），维修记录属历史资料，不级联删除。
 */
@Service
public class EquipmentAppService {

    static final Set<String> STATUS_VALUES = Set.of(
            DictEnums.EquipmentStatus.NORMAL.getCode(),
            DictEnums.EquipmentStatus.FAULT.getCode(),
            DictEnums.EquipmentStatus.MAINTAINING.getCode(),
            DictEnums.EquipmentStatus.DISABLED.getCode());

    private final IEquipmentRepository equipmentRepository;
    private final IReservoirRepository reservoirRepository;
    private final FileAppService fileAppService;

    public EquipmentAppService(IEquipmentRepository equipmentRepository,
                               IReservoirRepository reservoirRepository,
                               FileAppService fileAppService) {
        this.equipmentRepository = equipmentRepository;
        this.reservoirRepository = reservoirRepository;
        this.fileAppService = fileAppService;
    }

    public PageResult<EquipmentEntity> page(Long reservoirId, String equipmentType, String status,
                                            long current, long size) {
        if (reservoirId != null) {
            requireReservoir(reservoirId);
        }
        int offset = (int) Math.max(0, (current - 1) * size);
        List<EquipmentEntity> records = equipmentRepository.findPage(
                reservoirId, equipmentType, status, offset, (int) size);
        long total = equipmentRepository.countPage(reservoirId, equipmentType, status);
        return new PageResult<>(records, total, current, size);
    }

    public EquipmentEntity detail(Long id) {
        return requireEquipment(id);
    }

    @Transactional
    @OperationLog(module = "设备", action = "新增", targetType = "EQUIPMENT", targetIdSpel = "#result.id")
    public EquipmentEntity create(EquipmentCreateRequest request) {
        requireReservoir(request.reservoirId());
        EquipmentEntity entity = new EquipmentEntity();
        entity.setReservoirId(request.reservoirId());
        entity.setEquipmentName(request.equipmentName());
        entity.setEquipmentType(request.equipmentType());
        entity.setLocation(request.location());
        entity.setStatus(normalizedStatus(request.status()));
        entity.setPurchaseDate(request.purchaseDate());
        entity.setLastMaintenanceDate(request.lastMaintenanceDate());
        entity.setDescription(request.description());
        EquipmentEntity saved = equipmentRepository.save(entity);
        fileAppService.bind("EQUIPMENT", saved.getId(), request.attachmentIds());
        OperationLogContext.record("设备名称", null, saved.getEquipmentName());
        OperationLogContext.record("状态", null, saved.getStatus());
        return saved;
    }

    @Transactional
    @OperationLog(module = "设备", action = "修改", targetType = "EQUIPMENT", targetIdParam = "id")
    public EquipmentEntity update(Long id, EquipmentUpdateRequest request) {
        EquipmentEntity existing = requireEquipment(id);
        requireReservoir(request.reservoirId());
        validateStatus(request.status());

        String beforeName = existing.getEquipmentName();
        String beforeType = existing.getEquipmentType();
        String beforeLocation = existing.getLocation();
        String beforeStatus = existing.getStatus();
        existing.setReservoirId(request.reservoirId());
        existing.setEquipmentName(request.equipmentName());
        existing.setEquipmentType(request.equipmentType());
        existing.setLocation(request.location());
        existing.setStatus(request.status());
        existing.setPurchaseDate(request.purchaseDate());
        existing.setLastMaintenanceDate(request.lastMaintenanceDate());
        existing.setDescription(request.description());
        equipmentRepository.save(existing);
        fileAppService.replaceBind("EQUIPMENT", id, request.attachmentIds());
        EquipmentEntity latest = equipmentRepository.findById(id).orElse(existing);
        recordChange("设备名称", beforeName, latest.getEquipmentName());
        recordChange("设备类型", beforeType, latest.getEquipmentType());
        recordChange("安装位置", beforeLocation, latest.getLocation());
        recordChange("状态", beforeStatus, latest.getStatus());
        return latest;
    }

    @Transactional
    @OperationLog(module = "设备", action = "删除", targetType = "EQUIPMENT", targetIdParam = "id")
    public void delete(Long id) {
        EquipmentEntity equipment = requireEquipment(id);
        if (equipmentRepository.countMaintenances(id) > 0) {
            throw new BusinessException(409, "该设备存在维修记录，无法删除");
        }
        fileAppService.deleteByTarget("EQUIPMENT", id);
        equipmentRepository.deleteById(id);
        OperationLogContext.append("已物理删除设备「" + equipment.getEquipmentName() + "」");
    }

    /** 只记录真正变化的字段 */
    private void recordChange(String field, String before, String after) {
        String b = before == null ? null : before.trim();
        String a = after == null ? null : after.trim();
        if (java.util.Objects.equals(b, a)) {
            return;
        }
        OperationLogContext.record(field, b, a);
    }

    private void requireReservoir(Long reservoirId) {
        if (reservoirRepository.findById(reservoirId).isEmpty()) {
            throw new BusinessException(404, "水库不存在");
        }
    }

    private EquipmentEntity requireEquipment(Long id) {
        return equipmentRepository.findById(id)
                .orElseThrow(() -> new BusinessException(404, "设备不存在"));
    }

    private String normalizedStatus(String status) {
        if (status == null || status.isBlank()) {
            return DictEnums.EquipmentStatus.NORMAL.getCode();
        }
        validateStatus(status);
        return status;
    }

    private void validateStatus(String status) {
        if (status != null && !status.isBlank() && !STATUS_VALUES.contains(status)) {
            throw new BusinessException(400, "设备状态只允许：正常、故障、维修中、停用");
        }
    }
}
