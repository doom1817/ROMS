package com.reservoir.application.service;

import com.reservoir.api.dto.WorkbenchTodosResponse;
import com.reservoir.api.dto.WorkbenchTodosResponse.HazardTodoItem;
import com.reservoir.api.dto.WorkbenchTodosResponse.InspectorSummary;
import com.reservoir.api.dto.WorkbenchTodosResponse.ManagerSummary;
import com.reservoir.domain.equipment.adapter.repository.IEquipmentRepository;
import com.reservoir.domain.inspection.adapter.repository.IHazardRepository;
import com.reservoir.domain.inspection.adapter.repository.IInspectionRepository;
import com.reservoir.domain.inspection.model.entity.HazardEntity;
import com.reservoir.domain.monitor.adapter.repository.IWarningRepository;
import com.reservoir.types.common.RoleCodes;
import com.reservoir.types.context.LoginUser;
import com.reservoir.types.enums.DictEnums;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.List;

/**
 * 个人工作台待办聚合服务（P2-3）：
 * 按当前登录角色汇总高优先级的待办事项，避免值班人员在多个菜单间反复切换排查。
 */
@Service
public class WorkbenchAppService {

    private static final int TOP_LIMIT = 5;
    private static final int INSPECTOR_TASK_LIMIT = 20;
    private static final int DUE_SOON_DAYS = 2;

    private final IWarningRepository warningRepository;
    private final IHazardRepository hazardRepository;
    private final IInspectionRepository inspectionRepository;
    private final IEquipmentRepository equipmentRepository;

    public WorkbenchAppService(IWarningRepository warningRepository,
                               IHazardRepository hazardRepository,
                               IInspectionRepository inspectionRepository,
                               IEquipmentRepository equipmentRepository) {
        this.warningRepository = warningRepository;
        this.hazardRepository = hazardRepository;
        this.inspectionRepository = inspectionRepository;
        this.equipmentRepository = equipmentRepository;
    }

    public WorkbenchTodosResponse todos(LoginUser viewer) {
        LocalDate today = LocalDate.now();
        if (RoleCodes.INSPECTOR.equals(viewer.roleCode())) {
            return new WorkbenchTodosResponse(
                    viewer.roleCode(),
                    null,
                    buildInspectorSummary(viewer.id(), today));
        }
        return new WorkbenchTodosResponse(
                viewer.roleCode(),
                buildManagerSummary(today),
                null);
    }

    private ManagerSummary buildManagerSummary(LocalDate today) {
        long unprocessedWarnings = warningRepository.countUnprocessed();
        long pendingAssign = hazardRepository.countPage(
                null, null, DictEnums.HazardProcessStatus.PENDING.getCode(),
                null, false, null, false);
        long pendingRecheck = hazardRepository.countPage(
                null, null, DictEnums.HazardProcessStatus.PENDING_REVIEW.getCode(),
                null, false, null, false);
        long overdueCount = hazardRepository.countPage(
                null, null, null, null, false, null, true);
        long faultEquipment = equipmentRepository.countPage(
                null, null, DictEnums.EquipmentStatus.FAULT.getCode());

        List<HazardTodoItem> overdueItems = hazardRepository
                .findPage(null, null, null, null, false, null, true, 0, TOP_LIMIT)
                .stream()
                .map(h -> toTodoItem(h, today))
                .toList();
        List<HazardTodoItem> recheckItems = hazardRepository
                .findPage(null, null, DictEnums.HazardProcessStatus.PENDING_REVIEW.getCode(),
                        null, false, null, false, 0, TOP_LIMIT)
                .stream()
                .map(h -> toTodoItem(h, today))
                .toList();

        return new ManagerSummary(
                unprocessedWarnings, pendingAssign, pendingRecheck,
                overdueCount, faultEquipment, overdueItems, recheckItems);
    }

    private InspectorSummary buildInspectorSummary(Long inspectorId, LocalDate today) {
        String processing = DictEnums.HazardProcessStatus.PROCESSING.getCode();
        long processingCount = hazardRepository.countPage(
                null, null, processing, inspectorId, true, inspectorId, false);
        List<HazardEntity> assigned = hazardRepository.findPage(
                null, null, processing, inspectorId, true, inspectorId, false, 0, INSPECTOR_TASK_LIMIT);

        List<HazardTodoItem> items = assigned.stream()
                .map(h -> toTodoItem(h, today))
                .sorted(Comparator.comparing(HazardTodoItem::overdue).reversed()
                        .thenComparing(HazardTodoItem::returned).reversed()
                        .thenComparing(HazardTodoItem::dueDate, Comparator.nullsLast(Comparator.naturalOrder())))
                .toList();

        long returnedCount = items.stream().filter(HazardTodoItem::returned).count();
        long dueSoonOrOverdueCount = items.stream()
                .filter(i -> i.overdue() || i.dueSoon())
                .count();

        LocalDateTime dayStart = today.atStartOfDay();
        LocalDateTime dayEnd = today.plusDays(1).atStartOfDay().minusNanos(1);
        long todayInspections = inspectionRepository.countPage(
                null, inspectorId, null, dayStart, dayEnd);

        return new InspectorSummary(
                processingCount, returnedCount, dueSoonOrOverdueCount, todayInspections, items);
    }

    private HazardTodoItem toTodoItem(HazardEntity h, LocalDate today) {
        LocalDate due = h.getDueDate();
        boolean closed = DictEnums.HazardProcessStatus.PROCESSED.getCode().equals(h.getProcessStatus());
        boolean overdue = !closed && due != null && due.isBefore(today);
        boolean dueSoon = !closed && due != null && !overdue && !due.isAfter(today.plusDays(DUE_SOON_DAYS));
        boolean returned = Boolean.FALSE.equals(h.getRecheckPassed());
        return new HazardTodoItem(
                h.getId(), h.getReservoirId(), h.getHazardTitle(), h.getHazardLevel(),
                h.getPriority(), h.getProcessStatus(), due, overdue, dueSoon, returned,
                returned ? h.getRecheckResult() : null);
    }
}
