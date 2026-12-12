package com.reservoir.domain.monitor.model.entity;

import lombok.NoArgsConstructor;
import lombok.Setter;
import com.reservoir.types.exception.BusinessException;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 预警领域实体。状态流转在此收敛，不允许外部直接 set 状态。
 */
@Setter
@NoArgsConstructor
public class WarningEntity {
    private Long id;
    private Long reservoirId;
    private Long monitorDataId;
    private String warningType;
    private BigDecimal warningValue;
    private BigDecimal warningThreshold;
    private String warningLevel;
    private String warningContent;
    private String processStatus;
    private Long handlerId;
    private String processResult;
    private LocalDateTime createTime;
    private LocalDateTime processTime;
    private Integer version;
    private boolean voided;
    private String voidReason;
    private Long voidedBy;
    private LocalDateTime voidTime;
    private Long hazardId;
    private String processDecision;
    private Integer triggerCount;
    private LocalDateTime lastTriggerTime;

    /** 创建一个未处理预警 */
    public WarningEntity(Long reservoirId, Long monitorDataId, String warningType,
                         BigDecimal warningValue, BigDecimal warningThreshold,
                         String warningLevel, String warningContent) {
        this.reservoirId = reservoirId;
        this.monitorDataId = monitorDataId;
        this.warningType = warningType;
        this.warningValue = warningValue;
        this.warningThreshold = warningThreshold;
        this.warningLevel = warningLevel;
        this.warningContent = warningContent;
        this.processStatus = "未处理";
        this.createTime = LocalDateTime.now();
        this.version = 0;
        this.voided = false;
        this.triggerCount = 1;
        this.lastTriggerTime = this.createTime;
    }

    /** 冷却窗口内持续越限折叠：保留原未处理预警，累加触发次数并刷新峰值/更高级别 */
    public void mergeSustainedTrigger(BigDecimal latestValue, BigDecimal latestThreshold,
                                      String latestLevel, String latestContent,
                                      Long latestMonitorDataId, LocalDateTime triggerTime) {
        this.triggerCount = (this.triggerCount == null ? 1 : this.triggerCount) + 1;
        this.lastTriggerTime = triggerTime != null ? triggerTime : LocalDateTime.now();
        this.monitorDataId = latestMonitorDataId;
        if (latestValue != null && (this.warningValue == null
                || latestValue.compareTo(this.warningValue) >= 0)) {
            this.warningValue = latestValue;
            this.warningThreshold = latestThreshold;
            this.warningContent = latestContent;
        }
        // 若由“一般”升级为“严重”，同步抬升等级与文案
        if ("严重".equals(latestLevel) && !"严重".equals(this.warningLevel)) {
            this.warningLevel = latestLevel;
            this.warningThreshold = latestThreshold;
            this.warningContent = latestContent;
        }
    }

    /** 处置：未处理 → 已处理，重复处理抛 409 */
    public void process(Long handlerId, String result) {
        if (!"未处理".equals(this.processStatus)) {
            throw new BusinessException(409, "预警已处理，请勿重复处理");
        }
        if (result == null || result.isBlank()) {
            throw new BusinessException(400, "处理结果不能为空");
        }
        this.processStatus = "已处理";
        this.handlerId = handlerId;
        this.processResult = result;
        this.processTime = LocalDateTime.now();
    }

    public void voidIt(Long userId, String reason) {
        if (voided) {
            throw new BusinessException(409, "预警已作废");
        }
        this.voided = true;
        this.voidReason = reason;
        this.voidedBy = userId;
        this.voidTime = LocalDateTime.now();
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getReservoirId() { return reservoirId; }
    public Long getMonitorDataId() { return monitorDataId; }
    public String getWarningType() { return warningType; }
    public BigDecimal getWarningValue() { return warningValue; }
    public BigDecimal getWarningThreshold() { return warningThreshold; }
    public String getWarningLevel() { return warningLevel; }
    public String getWarningContent() { return warningContent; }
    public String getProcessStatus() { return processStatus; }
    public Long getHandlerId() { return handlerId; }
    public String getProcessResult() { return processResult; }
    public LocalDateTime getCreateTime() { return createTime; }
    public LocalDateTime getProcessTime() { return processTime; }
    public Integer getVersion() { return version; }
    public void setVersion(Integer version) { this.version = version; }
    public boolean isVoided() { return voided; }
    public String getVoidReason() { return voidReason; }
    public Long getVoidedBy() { return voidedBy; }
    public LocalDateTime getVoidTime() { return voidTime; }
    public Long getHazardId() { return hazardId; }
    public String getProcessDecision() { return processDecision; }
    public Integer getTriggerCount() { return triggerCount; }
    public LocalDateTime getLastTriggerTime() { return lastTriggerTime; }
}
