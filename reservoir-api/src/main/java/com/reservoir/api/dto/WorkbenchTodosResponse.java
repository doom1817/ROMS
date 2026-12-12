package com.reservoir.api.dto;

import java.time.LocalDate;
import java.util.List;

/**
 * 角色驱动的个人工作台待办聚合响应（GET /workbench/todos）。
 * ADMIN/MANAGER 填充 managerSummary，INSPECTOR 填充 inspectorSummary。
 */
public record WorkbenchTodosResponse(
        String roleCode,
        ManagerSummary managerSummary,
        InspectorSummary inspectorSummary) {

    public record ManagerSummary(
            long unprocessedWarningCount,
            long pendingAssignHazardCount,
            long pendingRecheckHazardCount,
            long overdueHazardCount,
            long faultEquipmentCount,
            List<HazardTodoItem> overdueHazards,
            List<HazardTodoItem> pendingRecheckHazards) {
    }

    public record InspectorSummary(
            long myProcessingHazardCount,
            long myReturnedHazardCount,
            long myDueSoonOrOverdueCount,
            long myTodayInspectionCount,
            List<HazardTodoItem> myAssignedHazards) {
    }

    public record HazardTodoItem(
            Long id,
            Long reservoirId,
            String hazardTitle,
            String hazardLevel,
            String priority,
            String processStatus,
            LocalDate dueDate,
            boolean overdue,
            boolean dueSoon,
            boolean returned,
            String recheckResult) {
    }
}
