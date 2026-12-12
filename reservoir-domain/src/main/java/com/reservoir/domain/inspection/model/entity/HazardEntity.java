package com.reservoir.domain.inspection.model.entity;

import lombok.NoArgsConstructor;
import lombok.Setter;
import com.reservoir.domain.inspection.model.valobj.HazardState;
import com.reservoir.domain.inspection.model.valobj.HazardStates;
import com.reservoir.types.exception.BusinessException;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 隐患领域实体。状态流转通过状态对象执行，外部不得直接 set 状态。
 */
@Setter
@NoArgsConstructor
public class HazardEntity {
    private Long id;
    private Long reservoirId;
    private Long reporterId;
    private String hazardTitle;
    private String hazardContent;
    private String hazardLevel;
    private String priority;
    private String location;
    private String processStatus;
    private Long assigneeId;
    private LocalDateTime assignTime;
    private LocalDate dueDate;
    private Long handlerId;
    private String handleResult;
    private LocalDateTime submitTime;
    private LocalDateTime reportTime;
    private LocalDateTime handleTime;
    private Long recheckId;
    private LocalDateTime recheckTime;
    private String recheckResult;
    private Boolean recheckPassed;
    private String closeType;
    private Integer version;
    private boolean voided;
    private String voidReason;
    private Long voidedBy;
    private LocalDateTime voidTime;
    private String sourceType;
    private Long inspectionId;

    public HazardEntity(Long reservoirId, Long reporterId, String title,
                        String content, String level, String location) {
        this.reservoirId = reservoirId;
        this.reporterId = reporterId;
        this.hazardTitle = title;
        this.hazardContent = content;
        this.hazardLevel = level;
        this.location = location;
        this.priority = "一般";
        this.processStatus = "待处理";
        this.reportTime = LocalDateTime.now();
        this.version = 0;
        this.voided = false;
        this.sourceType = "MANUAL";
    }

    /**
     * 状态流转统一入口。检查合法性后委托目标状态写字段。
     */
    public void transitTo(String target, Long operatorId, String result) {
        HazardState targetState = HazardStates.of(target);
        HazardState currentState = HazardStates.of(this.processStatus);
        if (!currentState.canTransitTo(target)) {
            throw new BusinessException(400,
                    "非法状态流转：" + processStatus + "不能转为" + target);
        }
        targetState.onEnter(this, operatorId, result);
    }

    /** 分派或重新分派：待处理→处理中、处理中→处理中（换人/改期限） */
    public void assign(Long newAssigneeId, LocalDate newDueDate, String newPriority) {
        if (!HazardStates.of(processStatus).canTransitTo("处理中")) {
            throw new BusinessException(409, "当前状态不能分派：" + processStatus);
        }
        if (newAssigneeId == null || newDueDate == null) {
            throw new BusinessException(400, "责任人与办理期限不能为空");
        }
        this.assigneeId = newAssigneeId;
        this.assignTime = LocalDateTime.now();
        this.dueDate = newDueDate;
        if (newPriority != null && !newPriority.isBlank()) {
            this.priority = newPriority;
        }
        this.processStatus = "处理中";
    }

    /** 责任人提交处理：处理中→待复核 */
    public void submit(String result, Long operatorId) {
        if (!HazardStates.of(processStatus).canTransitTo("待复核")) {
            throw new BusinessException(409, "当前状态不能提交处理：" + processStatus);
        }
        requireResult(result);
        this.handlerId = operatorId;
        this.handleResult = result;
        this.submitTime = LocalDateTime.now();
        this.processStatus = "待复核";
    }

    /** 待处理直通关闭（误报等）：待处理→已处理 */
    public void directClose(String result, Long operatorId) {
        if (!HazardStates.of(processStatus).canTransitTo("已处理")) {
            throw new BusinessException(409, "当前状态不能直接关闭：" + processStatus);
        }
        requireResult(result);
        this.handlerId = operatorId;
        this.handleResult = result;
        this.handleTime = LocalDateTime.now();
        this.closeType = "direct";
        this.processStatus = "已处理";
    }

    /** 复核退回：待复核 → 处理中，清空提交时间 */
    public void rejectReview(Long reviewerId, String opinion) {
        if (!"待复核".equals(processStatus)) {
            throw new BusinessException(409, "只有待复核状态可以退回");
        }
        if (opinion == null || opinion.isBlank()) {
            throw new BusinessException(400, "退回意见不能为空");
        }
        this.recheckId = reviewerId;
        this.recheckTime = LocalDateTime.now();
        this.recheckResult = opinion;
        this.recheckPassed = false;
        this.submitTime = null;
        this.processStatus = "处理中";
    }

    /** 复核通过：待复核 → 已处理（复核结论必填，改进方案 表 4-1） */
    public void passReview(Long reviewerId, String opinion) {
        if (!"待复核".equals(processStatus)) {
            throw new BusinessException(409, "只有待复核状态可以复核通过");
        }
        requireResult(opinion);
        this.recheckId = reviewerId;
        this.recheckTime = LocalDateTime.now();
        this.recheckResult = opinion;
        this.recheckPassed = true;
        this.handleTime = LocalDateTime.now();
        this.processStatus = "已处理";
    }

    private static void requireResult(String result) {
        if (result == null || result.isBlank()) {
            throw new BusinessException(400, "处理结果不能为空");
        }
    }

    public void voidIt(Long userId, String reason) {
        if (voided) {
            throw new BusinessException(409, "隐患已作废");
        }
        this.voided = true;
        this.voidReason = reason;
        this.voidedBy = userId;
        this.voidTime = LocalDateTime.now();
    }

    // --- getters / setters（状态字段禁止直接 set，仅持久化映射用）---
    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getReservoirId() { return reservoirId; }
    public Long getReporterId() { return reporterId; }
    public String getHazardTitle() { return hazardTitle; }
    public String getHazardContent() { return hazardContent; }
    public String getHazardLevel() { return hazardLevel; }
    public String getPriority() { return priority; }
    public void setPriority(String priority) { this.priority = priority; }
    public String getLocation() { return location; }
    public String getProcessStatus() { return processStatus; }
    public void setProcessStatus(String processStatus) { this.processStatus = processStatus; }
    public Long getAssigneeId() { return assigneeId; }
    public void setAssigneeId(Long assigneeId) { this.assigneeId = assigneeId; }
    public LocalDateTime getAssignTime() { return assignTime; }
    public void setAssignTime(LocalDateTime assignTime) { this.assignTime = assignTime; }
    public LocalDate getDueDate() { return dueDate; }
    public void setDueDate(LocalDate dueDate) { this.dueDate = dueDate; }
    public Long getHandlerId() { return handlerId; }
    public void setHandlerId(Long handlerId) { this.handlerId = handlerId; }
    public String getHandleResult() { return handleResult; }
    public void setHandleResult(String handleResult) { this.handleResult = handleResult; }
    public LocalDateTime getSubmitTime() { return submitTime; }
    public void setSubmitTime(LocalDateTime submitTime) { this.submitTime = submitTime; }
    public LocalDateTime getReportTime() { return reportTime; }
    public LocalDateTime getHandleTime() { return handleTime; }
    public void setHandleTime(LocalDateTime handleTime) { this.handleTime = handleTime; }
    public Long getRecheckId() { return recheckId; }
    public void setRecheckId(Long recheckId) { this.recheckId = recheckId; }
    public LocalDateTime getRecheckTime() { return recheckTime; }
    public void setRecheckTime(LocalDateTime recheckTime) { this.recheckTime = recheckTime; }
    public String getRecheckResult() { return recheckResult; }
    public void setRecheckResult(String recheckResult) { this.recheckResult = recheckResult; }
    public Boolean getRecheckPassed() { return recheckPassed; }
    public void setRecheckPassed(Boolean recheckPassed) { this.recheckPassed = recheckPassed; }
    public String getCloseType() { return closeType; }
    public void setCloseType(String closeType) { this.closeType = closeType; }
    public Integer getVersion() { return version; }
    public void setVersion(Integer version) { this.version = version; }
    public boolean isVoided() { return voided; }
    public String getVoidReason() { return voidReason; }
    public Long getVoidedBy() { return voidedBy; }
    public LocalDateTime getVoidTime() { return voidTime; }
    public String getSourceType() { return sourceType; }
    public Long getInspectionId() { return inspectionId; }
}
