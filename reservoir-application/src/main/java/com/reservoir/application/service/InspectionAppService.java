package com.reservoir.application.service;

import com.reservoir.api.dto.InspectionCreateRequest;
import com.reservoir.api.dto.InspectionItemRequest;
import com.reservoir.api.dto.InspectionTransferHazardRequest;
import com.reservoir.api.dto.InspectionUpdateRequest;
import com.reservoir.api.dto.VoidRequest;
import com.reservoir.domain.inspection.adapter.repository.IHazardRepository;
import com.reservoir.domain.inspection.adapter.repository.IInspectionRepository;
import com.reservoir.domain.inspection.model.entity.HazardEntity;
import com.reservoir.domain.inspection.model.entity.InspectionEntity;
import com.reservoir.domain.inspection.model.entity.InspectionItemEntity;
import com.reservoir.domain.inspection.model.valobj.InspectionItems;
import com.reservoir.domain.reservoir.adapter.repository.IReservoirRepository;
import com.reservoir.types.common.PageResult;
import com.reservoir.types.common.RoleCodes;
import com.reservoir.types.context.LoginUser;
import com.reservoir.types.context.OperationLogContext;
import com.reservoir.types.enums.DictEnums;
import com.reservoir.types.exception.BusinessException;
import com.reservoir.types.annotations.OperationLog;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * 巡检应用服务：巡检人由服务端绑定当前登录用户；INSPECTOR 的查询/详情/修改
 * 范围强制限定为本人记录，越权记录按不存在处理（404），避免存在性泄露。
 * 修改不改变原巡检人——巡检身份属于记录本身，禁止借更新转移给他人。
 *
 * <p>P5 起巡检状态不再由前端自由填写：提交了检查项就按检查项推导（见
 * {@link InspectionItems#deriveStatus}），显式传了 status 只用于校验两者不矛盾，
 * 矛盾直接 400 而不是静默覆盖。</p>
 */
@Service
public class InspectionAppService {

    static final Set<String> STATUS_VALUES = Set.of(
            DictEnums.InspectionStatus.NORMAL.getCode(),
            DictEnums.InspectionStatus.ABNORMAL.getCode(),
            DictEnums.InspectionStatus.UNCHECKED.getCode());

    private static final Set<String> ALLOWED_HAZARD_LEVELS = Set.of(
            DictEnums.HazardLevel.GENERAL.getCode(),
            DictEnums.HazardLevel.MAJOR.getCode(),
            DictEnums.HazardLevel.CRITICAL.getCode());

    private final IInspectionRepository inspectionRepository;
    private final IReservoirRepository reservoirRepository;
    private final FileAppService fileAppService;
    private final IHazardRepository hazardRepository;

    public InspectionAppService(IInspectionRepository inspectionRepository,
                                IReservoirRepository reservoirRepository,
                                FileAppService fileAppService) {
        this(inspectionRepository, reservoirRepository, fileAppService, null);
    }

    @Autowired
    public InspectionAppService(IInspectionRepository inspectionRepository,
                                IReservoirRepository reservoirRepository,
                                FileAppService fileAppService,
                                IHazardRepository hazardRepository) {
        this.inspectionRepository = inspectionRepository;
        this.reservoirRepository = reservoirRepository;
        this.fileAppService = fileAppService;
        this.hazardRepository = hazardRepository;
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

    /** 某条巡检的检查项明细，详情页单独取用 */
    public List<InspectionItemEntity> items(Long inspectionId, LoginUser viewer) {
        requireVisibleInspection(inspectionId, viewer);
        return inspectionRepository.findItems(inspectionId);
    }

    /** 按水库与工程分区（inspection_item.item_type）一次批量查询近期巡检及该分区明细，消除 N+1 */
    public List<ZoneInspection> recentByZone(Long reservoirId, String itemType, int limit, LoginUser viewer) {
        requireReservoir(reservoirId);
        if (itemType == null || !InspectionItems.ITEM_TYPES.contains(itemType)) {
            throw new BusinessException(400, "工程分区只允许：" + String.join("、", InspectionItems.ITEM_TYPES));
        }
        int safeLimit = Math.min(Math.max(limit, 1), 30);
        Long effectiveInspectorId = isInspector(viewer) ? viewer.id() : null;
        List<InspectionEntity> inspections = inspectionRepository.findRecentByReservoirAndItemType(
                reservoirId, itemType, effectiveInspectorId, safeLimit);
        if (inspections.isEmpty()) {
            return List.of();
        }
        List<Long> ids = inspections.stream().map(InspectionEntity::getId).toList();
        java.util.Map<Long, List<InspectionItemEntity>> grouped = inspectionRepository
                .findItemsByInspectionIds(ids, itemType).stream()
                .collect(java.util.stream.Collectors.groupingBy(InspectionItemEntity::getInspectionId));
        return inspections.stream()
                .map(insp -> new ZoneInspection(insp, grouped.getOrDefault(insp.getId(), List.of())))
                .toList();
    }

    public record ZoneInspection(InspectionEntity inspection, List<InspectionItemEntity> items) {
    }

    @Transactional
    @OperationLog(module = "巡检", action = "上报", targetType = "INSPECTION", targetIdSpel = "#result.id")
    public InspectionEntity create(InspectionCreateRequest request, LoginUser inspector) {
        requireReservoir(request.reservoirId());
        validateStatus(request.status());

        List<InspectionItemEntity> itemEntities = toItemEntities(request.items());
        List<String> results = itemEntities.stream().map(InspectionItemEntity::getResult).toList();
        // 检查项与显式状态矛盾则直接拒绝，不替用户做选择
        InspectionItems.requireConsistent(request.status(), results);

        InspectionEntity record = new InspectionEntity();
        record.setReservoirId(request.reservoirId());
        record.setInspectorId(inspector.id());
        record.setInspectionTime(request.inspectionTime() != null
                ? request.inspectionTime() : LocalDateTime.now());
        record.setInspectionContent(request.inspectionContent());
        record.setInspectionResult(request.inspectionResult());
        record.setStatus(resolveStatus(request.status(), results));
        record.setAttachmentUrl(request.attachmentUrl());
        InspectionEntity saved = inspectionRepository.save(record);

        inspectionRepository.replaceItems(saved.getId(), itemEntities);
        fileAppService.bind("INSPECTION", saved.getId(), request.attachmentIds());

        OperationLogContext.record("状态", null, saved.getStatus());
        appendItemSummary(saved, itemEntities);
        return saved;
    }

    @Transactional
    @OperationLog(module = "巡检", action = "修改", targetType = "INSPECTION", targetIdParam = "id")
    public InspectionEntity update(Long id, InspectionUpdateRequest request, LoginUser operator) {
        InspectionEntity existing = requireVisibleInspection(id, operator);
        if (existing.isVoided()) {
            throw new BusinessException(409, "巡检记录已作废，不可修改");
        }
        VersionGuard.check(existing.getVersion(), request.version());
        requireReservoir(request.reservoirId());
        validateStatus(request.status());

        // items 为 null 表示本次不改检查项，此时沿用库中已有结果参与状态推导
        boolean touchItems = request.items() != null;
        List<String> results = touchItems
                ? toItemEntities(request.items()).stream().map(InspectionItemEntity::getResult).toList()
                : inspectionRepository.findItems(id).stream().map(InspectionItemEntity::getResult).toList();

        if (!results.isEmpty()) {
            InspectionItems.requireConsistent(request.status(), results);
        }

        String beforeStatus = existing.getStatus();
        String beforeContent = existing.getInspectionContent();
        String beforeResult = existing.getInspectionResult();
        existing.setReservoirId(request.reservoirId());
        // 保持原巡检人不变
        existing.setInspectionTime(request.inspectionTime() != null
                ? request.inspectionTime() : existing.getInspectionTime());
        existing.setInspectionContent(request.inspectionContent());
        existing.setInspectionResult(request.inspectionResult());
        // 有检查项时按检查项推导；无检查项且未传 status 时保持原值，不被默认值覆盖
        String nextStatus = resolveStatus(request.status(), results);
        if (nextStatus != null) {
            existing.setStatus(nextStatus);
        }
        existing.setAttachmentUrl(request.attachmentUrl());
        inspectionRepository.save(existing);

        if (touchItems) {
            List<InspectionItemEntity> itemEntities = toItemEntities(request.items());
            inspectionRepository.replaceItems(id, itemEntities);
            appendItemSummary(existing, itemEntities);
        }

        fileAppService.replaceBind("INSPECTION", id, request.attachmentIds());
        // 重新读取，保证返回值与库中一致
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
        // 检查项依附主记录存在，随主记录一起清理，避免留下孤儿行
        inspectionRepository.deleteItems(id);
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

    /**
     * P2-1 巡检异常转隐患：仅异常且未作废的巡检记录允许转隐患，自动带出异常检查项的部位与说明，
     * 并记录 sourceType=INSPECTION 与 inspectionId 形成溯源闭环。
     */
    @Transactional
    @OperationLog(module = "巡检", action = "转隐患", targetType = "INSPECTION", targetIdParam = "id")
    public HazardEntity transferToHazard(Long id, InspectionTransferHazardRequest request, LoginUser operator) {
        InspectionEntity record = requireVisibleInspection(id, operator);
        if (record.isVoided()) {
            throw new BusinessException(409, "巡检记录已作废，不可转隐患");
        }
        if (!DictEnums.InspectionStatus.ABNORMAL.getCode().equals(record.getStatus())) {
            throw new BusinessException(400, "只有异常状态的巡检记录可以转报隐患");
        }
        String level = request == null || request.hazardLevel() == null || request.hazardLevel().isBlank()
                ? DictEnums.HazardLevel.GENERAL.getCode() : request.hazardLevel().trim();
        if (!ALLOWED_HAZARD_LEVELS.contains(level)) {
            throw new BusinessException(400, "隐患等级只允许：一般、较大、重大");
        }

        List<InspectionItemEntity> abnormalItems = inspectionRepository.findItems(id).stream()
                .filter(i -> DictEnums.InspectionStatus.ABNORMAL.getCode().equals(i.getResult()))
                .toList();

        String title = request != null && request.hazardTitle() != null && !request.hazardTitle().isBlank()
                ? request.hazardTitle().trim()
                : buildDefaultHazardTitle(id, abnormalItems);
        String location = request != null && request.location() != null && !request.location().isBlank()
                ? request.location().trim()
                : buildDefaultHazardLocation(abnormalItems);
        String content = request != null && request.hazardContent() != null && !request.hazardContent().isBlank()
                ? request.hazardContent().trim()
                : buildDefaultHazardContent(record, abnormalItems);

        HazardEntity hazard = new HazardEntity(
                record.getReservoirId(),
                operator.id(),
                truncate(title, 100),
                truncate(content, 500),
                level,
                truncate(location, 200));
        hazard.setSourceType("INSPECTION");
        hazard.setInspectionId(record.getId());
        HazardEntity saved = hazardRepository.save(hazard);
        OperationLogContext.append("由异常巡检 #" + id + " 转出隐患 #" + saved.getId() + "（" + saved.getHazardTitle() + "）");
        return saved;
    }

    private String buildDefaultHazardTitle(Long inspectionId, List<InspectionItemEntity> abnormalItems) {
        if (!abnormalItems.isEmpty()) {
            String types = abnormalItems.stream()
                    .map(InspectionItemEntity::getItemType)
                    .distinct()
                    .reduce((a, b) -> a + "、" + b)
                    .orElse("巡检项");
            return "巡检异常转隐患：" + types + "（巡检 #" + inspectionId + "）";
        }
        return "巡检异常转隐患（巡检 #" + inspectionId + "）";
    }

    private String buildDefaultHazardLocation(List<InspectionItemEntity> abnormalItems) {
        String loc = abnormalItems.stream()
                .map(InspectionItemEntity::getLocation)
                .filter(s -> s != null && !s.isBlank())
                .distinct()
                .reduce((a, b) -> a + "；" + b)
                .orElse(null);
        return loc;
    }

    private String buildDefaultHazardContent(InspectionEntity record, List<InspectionItemEntity> abnormalItems) {
        StringBuilder sb = new StringBuilder();
        if (!abnormalItems.isEmpty()) {
            for (InspectionItemEntity item : abnormalItems) {
                if (sb.length() > 0) {
                    sb.append("；");
                }
                sb.append(item.getItemType());
                if (item.getLocation() != null && !item.getLocation().isBlank()) {
                    sb.append("（").append(item.getLocation()).append("）");
                }
                if (item.getDescription() != null && !item.getDescription().isBlank()) {
                    sb.append("：").append(item.getDescription());
                }
            }
        }
        if (record.getInspectionResult() != null && !record.getInspectionResult().isBlank()) {
            if (sb.length() > 0) {
                sb.append("。巡检结论：");
            }
            sb.append(record.getInspectionResult());
        }
        return sb.length() == 0 ? record.getInspectionContent() : sb.toString();
    }

    private String truncate(String text, int maxLen) {
        if (text == null || text.length() <= maxLen) {
            return text;
        }
        return text.substring(0, maxLen);
    }

    /**
     * 主状态口径：有检查项就按检查项推导，没有检查项才用前端传入值，
     * 两者都没有时默认"正常"（兼容不改检查项的历史数据）。
     */
    private String resolveStatus(String declaredStatus, List<String> results) {
        String derived = InspectionItems.deriveStatus(results);
        if (derived != null) {
            return derived;
        }
        if (declaredStatus != null && !declaredStatus.isBlank()) {
            return declaredStatus.trim();
        }
        return null;
    }

    private List<InspectionItemEntity> toItemEntities(List<InspectionItemRequest> items) {
        if (items == null || items.isEmpty()) {
            return List.of();
        }
        List<String> itemTypes = new ArrayList<>(items.size());
        List<String> results = new ArrayList<>(items.size());
        for (InspectionItemRequest item : items) {
            itemTypes.add(item.itemType());
            results.add(item.result());
        }
        // 领域规则统一校验对象与结果取值，返回规范化后的结果
        List<String> normalized = InspectionItems.validate(itemTypes, results);

        List<InspectionItemEntity> entities = new ArrayList<>(items.size());
        for (int i = 0; i < items.size(); i++) {
            InspectionItemRequest item = items.get(i);
            InspectionItemEntity entity = new InspectionItemEntity();
            entity.setItemType(item.itemType().trim());
            entity.setResult(normalized.get(i));
            entity.setLocation(trimToNull(item.location()));
            entity.setDescription(trimToNull(item.description()));
            entities.add(entity);
        }
        return entities;
    }

    /** 检查项写一条汇总日志，不逐项刷屏 */
    private void appendItemSummary(InspectionEntity record, List<InspectionItemEntity> items) {
        if (items.isEmpty()) {
            return;
        }
        long abnormal = items.stream()
                .filter(i -> DictEnums.InspectionStatus.ABNORMAL.getCode().equals(i.getResult()))
                .count();
        long unchecked = items.stream()
                .filter(i -> DictEnums.InspectionStatus.UNCHECKED.getCode().equals(i.getResult()))
                .count();
        StringBuilder sb = new StringBuilder("检查项 ").append(items.size()).append(" 项：");
        sb.append("正常 ").append(items.size() - abnormal - unchecked).append(" 项");
        sb.append("，异常 ").append(abnormal).append(" 项");
        sb.append("，无法检查 ").append(unchecked).append(" 项");
        if (abnormal + unchecked > 0) {
            sb.append("（异常/无法检查：");
            sb.append(items.stream()
                    .filter(i -> !DictEnums.InspectionStatus.NORMAL.getCode().equals(i.getResult()))
                    .map(InspectionItemEntity::getItemType)
                    .reduce((a, b) -> a + "、" + b)
                    .orElse(""));
            sb.append("）");
        }
        OperationLogContext.append(sb.toString());
    }

    private String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    /** 只记录真正变化的字段，避免日志被大量"未改动"条目淹没 */
    private void recordChanges(String field, String before, String after) {
        String b = before == null ? null : before.trim();
        String a = after == null ? null : after.trim();
        if (Objects.equals(b, a)) {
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

    private void validateStatus(String status) {
        if (status != null && !status.isBlank() && !STATUS_VALUES.contains(status)) {
            throw new BusinessException(400,
                    "巡检状态只允许：" + String.join("、", DictEnums.InspectionStatus.NORMAL.getCode(),
                            DictEnums.InspectionStatus.ABNORMAL.getCode(),
                            DictEnums.InspectionStatus.UNCHECKED.getCode()));
        }
    }
}
