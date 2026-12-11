package com.reservoir.application.service;

import com.reservoir.api.dto.InspectionCreateRequest;
import com.reservoir.api.dto.InspectionUpdateRequest;
import com.reservoir.api.dto.VoidRequest;
import com.reservoir.domain.inspection.adapter.repository.IInspectionRepository;
import com.reservoir.domain.inspection.model.entity.InspectionEntity;
import com.reservoir.domain.reservoir.adapter.repository.IReservoirRepository;
import com.reservoir.types.common.PageResult;
import com.reservoir.types.common.RoleCodes;
import com.reservoir.types.context.LoginUser;
import com.reservoir.types.context.OperationLogContext;
import com.reservoir.types.exception.BusinessException;
import com.reservoir.types.annotations.OperationLog;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;

/**
 * 巡检应用服务：巡检人由服务端绑定当前登录用户；INSPECTOR 的查询/详情/修改
 * 范围强制限定为本人记录，越权记录按不存在处理（404），避免存在性泄露。
 * 修改不改变原巡检人——巡检身份属于记录本身，禁止借更新转移给他人。
 */
@Service
public class InspectionAppService {

    static final Set<String> STATUS_VALUES = Set.of(
            com.reservoir.types.enums.DictEnums.InspectionStatus.NORMAL.getCode(),
            com.reservoir.types.enums.DictEnums.InspectionStatus.ABNORMAL.getCode());

    private final IInspectionRepository inspectionRepository;
    private final IReservoirRepository reservoirRepository;
    private final FileAppService fileAppService;

    public InspectionAppService(IInspectionRepository inspectionRepository,
                                IReservoirRepository reservoirRepository,
                                FileAppService fileAppService) {
        this.inspectionRepository = inspectionRepository;
        this.reservoirRepository = reservoirRepository;
        this.fileAppService = fileAppService;
    }

    public PageResult<InspectionEntity> page(Long reservoirId, Long inspectorId, String status,
                                             LocalDateTime startTime, LocalDateTime endTime,
                                             long current, long size, LoginUser viewer) {
        if (startTime != null && endTime != null && startTime.isAfter(endTime)) {
            throw new BusinessException(400, "开始时间不能晚于结束时间");
        }
        if (reservoirId != null && reservoirRepository.findById(reservoirId).isEmpty()) {
            throw new BusinessException(404, "水库不存在");
        }
        Long effectiveInspectorId = isInspector(viewer) ? viewer.id() : inspectorId;
        int offset = (int) Math.max(0, (current - 1) * size);
        List<InspectionEntity> records = inspectionRepository.findPage(
                reservoirId, effectiveInspectorId, status, startTime, endTime, offset, (int) size);
        long total = inspectionRepository.countPage(
                reservoirId, effectiveInspectorId, status, startTime, endTime);
        return new PageResult<>(records, total, current, size);
    }

    public InspectionEntity detail(Long id, LoginUser viewer) {
        return requireVisibleInspection(id, viewer);
    }

    @Transactional
    @OperationLog(module = "巡检", action = "上报", targetType = "INSPECTION", targetIdSpel = "#result.id")
    public InspectionEntity create(InspectionCreateRequest request, LoginUser inspector) {
        requireReservoir(request.reservoirId());
        validateStatus(request.status());
        InspectionEntity record = new InspectionEntity();
        record.setReservoirId(request.reservoirId());
        record.setInspectorId(inspector.id());
        record.setInspectionTime(request.inspectionTime() != null
                ? request.inspectionTime() : LocalDateTime.now());
        record.setInspectionContent(request.inspectionContent());
        record.setInspectionResult(request.inspectionResult());
        record.setStatus(normalizedStatus(request.status()));
        record.setAttachmentUrl(request.attachmentUrl());
        InspectionEntity saved = inspectionRepository.save(record);
        fileAppService.bind("INSPECTION", saved.getId(), request.attachmentIds());
        OperationLogContext.record("状态", null, saved.getStatus());
        return saved;
    }

    @Transactional
    @OperationLog(module = "巡检", action = "修改", targetType = "INSPECTION", targetIdParam = "id")
    public InspectionEntity update(Long id, InspectionUpdateRequest request, LoginUser operator) {
        InspectionEntity existing = requireVisibleInspection(id, operator);
        if (existing.isVoided()) {
            throw new BusinessException(409, "巡检记录已作废，不可修改");
        }
        requireReservoir(request.reservoirId());
        validateStatus(request.status());

        String beforeStatus = existing.getStatus();
        String beforeContent = existing.getInspectionContent();
        String beforeResult = existing.getInspectionResult();
        existing.setReservoirId(request.reservoirId());
        // 保持原巡检人不变
        existing.setInspectionTime(request.inspectionTime() != null
                ? request.inspectionTime() : existing.getInspectionTime());
        existing.setInspectionContent(request.inspectionContent());
        existing.setInspectionResult(request.inspectionResult());
        existing.setStatus(request.status());
        existing.setAttachmentUrl(request.attachmentUrl());
        inspectionRepository.save(existing);
        fileAppService.replaceBind("INSPECTION", id, request.attachmentIds());
        // 重新读取，保证返回值与库中一致（status 为空时库中保留原值）
        InspectionEntity latest = inspectionRepository.findById(id).orElse(existing);
        recordChanges("状态", beforeStatus, latest.getStatus());
        recordChanges("巡检内容", beforeContent, latest.getInspectionContent());
        recordChanges("巡检结果", beforeResult, latest.getInspectionResult());
        return latest;
    }

    @Transactional
    @OperationLog(module = "巡检", action = "删除", targetType = "INSPECTION", targetIdParam = "id")
    public void delete(Long id) {
        requireInspection(id);
        fileAppService.deleteByTarget("INSPECTION", id);
        inspectionRepository.deleteById(id);
        OperationLogContext.append("已物理删除巡检记录 #" + id);
    }

    /** 逻辑作废（P1a）：误报巡检保留证据，列表与统计不再计入；二次作废返回 409 */
    @Transactional
    @OperationLog(module = "巡检", action = "作废", targetType = "INSPECTION", targetIdParam = "id")
    public void voidInspection(Long id, VoidRequest request, LoginUser operator) {
        InspectionEntity record = requireInspection(id);
        record.voidIt(operator.id(), request.reason());
        inspectionRepository.save(record);
        OperationLogContext.record("状态", null, "已作废");
        OperationLogContext.record("作废原因", null, request.reason());
    }

    /** 只记录真正变化的字段，避免日志被大量"未改动"条目淹没 */
    private void recordChanges(String field, String before, String after) {
        String b = before == null ? null : before.trim();
        String a = after == null ? null : after.trim();
        if (java.util.Objects.equals(b, a)) {
            return;
        }
        OperationLogContext.record(field, b, a);
    }

    private boolean isInspector(LoginUser user) {
        return RoleCodes.INSPECTOR.equals(user.roleCode());
    }

    private InspectionEntity requireVisibleInspection(Long id, LoginUser viewer) {
        InspectionEntity record = requireInspection(id);
        if (isInspector(viewer) && !viewer.id().equals(record.getInspectorId())) {
            throw new BusinessException(404, "巡检记录不存在");
        }
        return record;
    }

    private InspectionEntity requireInspection(Long id) {
        return inspectionRepository.findById(id)
                .orElseThrow(() -> new BusinessException(404, "巡检记录不存在"));
    }

    private void requireReservoir(Long reservoirId) {
        if (reservoirRepository.findById(reservoirId).isEmpty()) {
            throw new BusinessException(404, "水库不存在");
        }
    }

    private String normalizedStatus(String status) {
        if (status == null || status.isBlank()) {
            return com.reservoir.types.enums.DictEnums.InspectionStatus.NORMAL.getCode();
        }
        validateStatus(status);
        return status;
    }

    private void validateStatus(String status) {
        if (status != null && !status.isBlank() && !STATUS_VALUES.contains(status)) {
            throw new BusinessException(400, "巡检状态只允许：正常、异常");
        }
    }
}
