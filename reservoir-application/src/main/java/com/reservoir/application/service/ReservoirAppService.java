package com.reservoir.application.service;

import com.reservoir.api.dto.ReservoirCreateRequest;
import com.reservoir.api.dto.ReservoirOption;
import com.reservoir.api.dto.ReservoirResponse;
import com.reservoir.api.dto.ReservoirUpdateRequest;
import com.reservoir.domain.reservoir.adapter.repository.IReservoirRepository;
import com.reservoir.domain.reservoir.model.entity.ReservoirEntity;
import com.reservoir.types.common.PageResult;
import com.reservoir.types.exception.BusinessException;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * 水库档案应用服务。
 * 删除前由仓储检查六类关联数据（监测/设备/巡检/隐患/预警/AI报告），
 * 存在关联时返回 409，不级联删除，避免产生数据孤儿。
 */
@Service
public class ReservoirAppService {

    private final IReservoirRepository reservoirRepository;

    public ReservoirAppService(IReservoirRepository reservoirRepository) {
        this.reservoirRepository = reservoirRepository;
    }

    public PageResult<ReservoirResponse> page(String keyword, long current, long size) {
        int offset = (int) Math.max(0, (current - 1) * size);
        List<ReservoirEntity> records = reservoirRepository.findPage(keyword, offset, (int) size);
        long total = reservoirRepository.countPage(keyword);
        return new PageResult<>(records.stream().map(this::toResponse).toList(), total, current, size);
    }

    public List<ReservoirOption> options() {
        return reservoirRepository.findAll().stream()
                .map(entity -> new ReservoirOption(entity.getId(), entity.getReservoirName()))
                .toList();
    }

    public ReservoirResponse detail(Long id) {
        return toResponse(requireReservoir(id));
    }

    public ReservoirResponse create(ReservoirCreateRequest request) {
        ReservoirEntity entity = new ReservoirEntity();
        applyFields(entity, request);
        return toResponse(reservoirRepository.save(entity));
    }

    public ReservoirResponse update(Long id, ReservoirUpdateRequest request) {
        ReservoirEntity entity = requireReservoir(id);
        applyFields(entity, request);
        return toResponse(reservoirRepository.save(entity));
    }

    public void delete(Long id) {
        requireReservoir(id);
        if (reservoirRepository.hasAnyReference(id)) {
            throw new BusinessException(409,
                    "水库下存在关联数据（监测/设备/巡检/隐患/预警/AI报告），无法删除");
        }
        reservoirRepository.deleteById(id);
    }

    private ReservoirEntity requireReservoir(Long id) {
        return reservoirRepository.findById(id)
                .orElseThrow(() -> new BusinessException(404, "水库不存在"));
    }

    private void applyFields(ReservoirEntity entity, ReservoirCreateRequest request) {
        applyFields(entity, request.reservoirName(), request.location(), request.managementUnit(),
                request.designedCapacity(), request.normalWaterLevel(), request.warningWaterLevel(),
                request.warningRainfall(), request.description());
    }

    private void applyFields(ReservoirEntity entity, ReservoirUpdateRequest request) {
        applyFields(entity, request.reservoirName(), request.location(), request.managementUnit(),
                request.designedCapacity(), request.normalWaterLevel(), request.warningWaterLevel(),
                request.warningRainfall(), request.description());
    }

    private void applyFields(ReservoirEntity entity, String reservoirName, String location,
                             String managementUnit, java.math.BigDecimal designedCapacity,
                             java.math.BigDecimal normalWaterLevel, java.math.BigDecimal warningWaterLevel,
                             java.math.BigDecimal warningRainfall, String description) {
        entity.setReservoirName(reservoirName);
        entity.setLocation(location);
        entity.setManagementUnit(managementUnit);
        entity.setDesignedCapacity(designedCapacity);
        entity.setNormalWaterLevel(normalWaterLevel);
        entity.setWarningWaterLevel(warningWaterLevel);
        entity.setWarningRainfall(warningRainfall);
        entity.setDescription(description);
    }

    private ReservoirResponse toResponse(ReservoirEntity e) {
        return new ReservoirResponse(e.getId(), e.getReservoirName(), e.getLocation(),
                e.getManagementUnit(), e.getDesignedCapacity(), e.getNormalWaterLevel(),
                e.getWarningWaterLevel(), e.getWarningRainfall(), e.getDescription(),
                e.getCreateTime(), e.getUpdateTime());
    }
}
