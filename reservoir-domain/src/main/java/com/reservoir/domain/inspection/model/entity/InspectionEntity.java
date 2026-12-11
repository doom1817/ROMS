package com.reservoir.domain.inspection.model.entity;

import com.reservoir.types.exception.BusinessException;

import java.time.LocalDateTime;

/** InspectionEntity 领域实体，纯 POJO，不带 ORM 注解。 */
public class InspectionEntity {
    private Long id;
    private Long reservoirId;
    private Long inspectorId;
    private LocalDateTime inspectionTime;
    private String inspectionContent;
    private String inspectionResult;
    private String status;
    private String attachmentUrl;
    private LocalDateTime createTime;
    private Integer version;
    private boolean voided;
    private String voidReason;
    private Long voidedBy;
    private LocalDateTime voidTime;

    public InspectionEntity() {}

    /** 逻辑作废（P1a）：记录保留但所有列表/统计默认排除；二次作废返回 409 */
    public void voidIt(Long userId, String reason) {
        if (voided) {
            throw new BusinessException(409, "巡检记录已作废");
        }
        this.voided = true;
        this.voidReason = reason;
        this.voidedBy = userId;
        this.voidTime = LocalDateTime.now();
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getReservoirId() { return reservoirId; }
    public void setReservoirId(Long reservoirId) { this.reservoirId = reservoirId; }
    public Long getInspectorId() { return inspectorId; }
    public void setInspectorId(Long inspectorId) { this.inspectorId = inspectorId; }
    public LocalDateTime getInspectionTime() { return inspectionTime; }
    public void setInspectionTime(LocalDateTime inspectionTime) { this.inspectionTime = inspectionTime; }
    public String getInspectionContent() { return inspectionContent; }
    public void setInspectionContent(String inspectionContent) { this.inspectionContent = inspectionContent; }
    public String getInspectionResult() { return inspectionResult; }
    public void setInspectionResult(String inspectionResult) { this.inspectionResult = inspectionResult; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public String getAttachmentUrl() { return attachmentUrl; }
    public void setAttachmentUrl(String attachmentUrl) { this.attachmentUrl = attachmentUrl; }
    public LocalDateTime getCreateTime() { return createTime; }
    public void setCreateTime(LocalDateTime createTime) { this.createTime = createTime; }
    public Integer getVersion() { return version; }
    public void setVersion(Integer version) { this.version = version; }
    public boolean isVoided() { return voided; }
    public void setVoided(boolean voided) { this.voided = voided; }
    public String getVoidReason() { return voidReason; }
    public Long getVoidedBy() { return voidedBy; }
    public LocalDateTime getVoidTime() { return voidTime; }
}
