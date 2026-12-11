package com.reservoir.domain.equipment.model.entity;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** MaintenanceEntity 领域实体，纯 POJO，不带 ORM 注解。 */
public class MaintenanceEntity {
    private Long id;
    private Long equipmentId;
    private LocalDateTime maintenanceTime;
    private String maintenanceContent;
    private String maintenancePerson;
    private BigDecimal maintenanceCost;
    private String remark;
    private LocalDateTime createTime;
    private Integer version;
    private boolean voided;

    public MaintenanceEntity() {}

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getEquipmentId() { return equipmentId; }
    public void setEquipmentId(Long equipmentId) { this.equipmentId = equipmentId; }
    public LocalDateTime getMaintenanceTime() { return maintenanceTime; }
    public void setMaintenanceTime(LocalDateTime maintenanceTime) { this.maintenanceTime = maintenanceTime; }
    public String getMaintenanceContent() { return maintenanceContent; }
    public void setMaintenanceContent(String maintenanceContent) { this.maintenanceContent = maintenanceContent; }
    public String getMaintenancePerson() { return maintenancePerson; }
    public void setMaintenancePerson(String maintenancePerson) { this.maintenancePerson = maintenancePerson; }
    public BigDecimal getMaintenanceCost() { return maintenanceCost; }
    public void setMaintenanceCost(BigDecimal maintenanceCost) { this.maintenanceCost = maintenanceCost; }
    public String getRemark() { return remark; }
    public void setRemark(String remark) { this.remark = remark; }
    public LocalDateTime getCreateTime() { return createTime; }
    public void setCreateTime(LocalDateTime createTime) { this.createTime = createTime; }
    public Integer getVersion() { return version; }
    public void setVersion(Integer version) { this.version = version; }
    public boolean isVoided() { return voided; }
    public void setVoided(boolean voided) { this.voided = voided; }
}
