package com.reservoir.domain.reservoir.model.entity;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** ReservoirEntity 领域实体，纯 POJO，不带 ORM 注解。 */
public class ReservoirEntity {
    private Long id;
    private String reservoirName;
    private String location;
    private String managementUnit;
    private BigDecimal designedCapacity;
    private BigDecimal normalWaterLevel;
    private BigDecimal warningWaterLevel;
    private BigDecimal guaranteeWaterLevel;
    private BigDecimal warningRainfall;
    private String description;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
    private Integer version;
    private boolean voided;

    public ReservoirEntity() {}

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getReservoirName() { return reservoirName; }
    public void setReservoirName(String reservoirName) { this.reservoirName = reservoirName; }
    public String getLocation() { return location; }
    public void setLocation(String location) { this.location = location; }
    public String getManagementUnit() { return managementUnit; }
    public void setManagementUnit(String managementUnit) { this.managementUnit = managementUnit; }
    public BigDecimal getDesignedCapacity() { return designedCapacity; }
    public void setDesignedCapacity(BigDecimal designedCapacity) { this.designedCapacity = designedCapacity; }
    public BigDecimal getNormalWaterLevel() { return normalWaterLevel; }
    public void setNormalWaterLevel(BigDecimal normalWaterLevel) { this.normalWaterLevel = normalWaterLevel; }
    public BigDecimal getWarningWaterLevel() { return warningWaterLevel; }
    public void setWarningWaterLevel(BigDecimal warningWaterLevel) { this.warningWaterLevel = warningWaterLevel; }
    public BigDecimal getGuaranteeWaterLevel() { return guaranteeWaterLevel; }
    public void setGuaranteeWaterLevel(BigDecimal guaranteeWaterLevel) { this.guaranteeWaterLevel = guaranteeWaterLevel; }
    public BigDecimal getWarningRainfall() { return warningRainfall; }
    public void setWarningRainfall(BigDecimal warningRainfall) { this.warningRainfall = warningRainfall; }
    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }
    public LocalDateTime getCreateTime() { return createTime; }
    public void setCreateTime(LocalDateTime createTime) { this.createTime = createTime; }
    public LocalDateTime getUpdateTime() { return updateTime; }
    public void setUpdateTime(LocalDateTime updateTime) { this.updateTime = updateTime; }
    public Integer getVersion() { return version; }
    public void setVersion(Integer version) { this.version = version; }
    public boolean isVoided() { return voided; }
    public void setVoided(boolean voided) { this.voided = voided; }
}
