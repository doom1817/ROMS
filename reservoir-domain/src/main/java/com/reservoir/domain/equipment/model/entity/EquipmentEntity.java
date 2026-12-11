package com.reservoir.domain.equipment.model.entity;

import java.time.LocalDate;
import java.time.LocalDateTime;

/** EquipmentEntity 领域实体，纯 POJO，不带 ORM 注解。 */
public class EquipmentEntity {
    private Long id;
    private Long reservoirId;
    private String equipmentName;
    private String equipmentType;
    private String location;
    private String status;
    private LocalDate purchaseDate;
    private LocalDate lastMaintenanceDate;
    private String description;
    private LocalDateTime createTime;
    private Integer version;
    private boolean voided;

    public EquipmentEntity() {}

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getReservoirId() { return reservoirId; }
    public void setReservoirId(Long reservoirId) { this.reservoirId = reservoirId; }
    public String getEquipmentName() { return equipmentName; }
    public void setEquipmentName(String equipmentName) { this.equipmentName = equipmentName; }
    public String getEquipmentType() { return equipmentType; }
    public void setEquipmentType(String equipmentType) { this.equipmentType = equipmentType; }
    public String getLocation() { return location; }
    public void setLocation(String location) { this.location = location; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public LocalDate getPurchaseDate() { return purchaseDate; }
    public void setPurchaseDate(LocalDate purchaseDate) { this.purchaseDate = purchaseDate; }
    public LocalDate getLastMaintenanceDate() { return lastMaintenanceDate; }
    public void setLastMaintenanceDate(LocalDate lastMaintenanceDate) { this.lastMaintenanceDate = lastMaintenanceDate; }
    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }
    public LocalDateTime getCreateTime() { return createTime; }
    public void setCreateTime(LocalDateTime createTime) { this.createTime = createTime; }
    public Integer getVersion() { return version; }
    public void setVersion(Integer version) { this.version = version; }
    public boolean isVoided() { return voided; }
    public void setVoided(boolean voided) { this.voided = voided; }
}
