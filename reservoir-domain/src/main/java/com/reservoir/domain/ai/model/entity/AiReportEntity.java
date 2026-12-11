package com.reservoir.domain.ai.model.entity;

import java.time.LocalDateTime;

/** AiReportEntity 领域实体，纯 POJO，不带 ORM 注解。 */
public class AiReportEntity {
    private Long id;
    private Long reservoirId;
    private String reportTitle;
    private String reportType;
    private String reportContent;
    private Long generatedBy;
    private LocalDateTime createTime;
    private Integer version;
    private boolean voided;

    public AiReportEntity() {}

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getReservoirId() { return reservoirId; }
    public void setReservoirId(Long reservoirId) { this.reservoirId = reservoirId; }
    public String getReportTitle() { return reportTitle; }
    public void setReportTitle(String reportTitle) { this.reportTitle = reportTitle; }
    public String getReportType() { return reportType; }
    public void setReportType(String reportType) { this.reportType = reportType; }
    public String getReportContent() { return reportContent; }
    public void setReportContent(String reportContent) { this.reportContent = reportContent; }
    public Long getGeneratedBy() { return generatedBy; }
    public void setGeneratedBy(Long generatedBy) { this.generatedBy = generatedBy; }
    public LocalDateTime getCreateTime() { return createTime; }
    public void setCreateTime(LocalDateTime createTime) { this.createTime = createTime; }
    public Integer getVersion() { return version; }
    public void setVersion(Integer version) { this.version = version; }
    public boolean isVoided() { return voided; }
    public void setVoided(boolean voided) { this.voided = voided; }
}
