package com.reservoir.domain.monitor.model.entity;

import com.reservoir.types.exception.BusinessException;
import lombok.Setter;
import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 监测数据领域实体。纯 POJO，不带任何 ORM 注解。
 */
@Setter
public class MonitorDataEntity {
    private Long id;
    private Long reservoirId;
    private LocalDateTime monitorTime;
    private BigDecimal waterLevel;
    private BigDecimal rainfall;
    private BigDecimal storageCapacity;
    private String dataSource;
    private String remark;
    private LocalDateTime createTime;
    private Integer version;
    private boolean voided;
    private String voidReason;
    private Long voidedBy;
    private LocalDateTime voidTime;

    public MonitorDataEntity() {
    }

    public MonitorDataEntity(Long reservoirId, LocalDateTime monitorTime,
                             BigDecimal waterLevel, BigDecimal rainfall,
                             BigDecimal storageCapacity, String dataSource, String remark) {
        this.reservoirId = reservoirId;
        this.monitorTime = monitorTime;
        this.waterLevel = waterLevel;
        this.rainfall = rainfall;
        this.storageCapacity = storageCapacity;
        this.dataSource = dataSource;
        this.remark = remark;
        this.version = 0;
        this.voided = false;
    }

    /** 至少一项监测值非空，否则无意义 */
    public boolean hasAnyMonitorValue() {
        return waterLevel != null || rainfall != null || storageCapacity != null;
    }

    public void voidIt(Long userId, String reason) {
        if (voided) {
            throw new BusinessException(409, "监测数据已作废");
        }
        this.voided = true;
        this.voidReason = reason;
        this.voidedBy = userId;
        this.voidTime = LocalDateTime.now();
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getReservoirId() { return reservoirId; }
    public LocalDateTime getMonitorTime() { return monitorTime; }
    public BigDecimal getWaterLevel() { return waterLevel; }
    public BigDecimal getRainfall() { return rainfall; }
    public BigDecimal getStorageCapacity() { return storageCapacity; }
    public String getDataSource() { return dataSource; }
    public String getRemark() { return remark; }
    public LocalDateTime getCreateTime() { return createTime; }
    public void setCreateTime(LocalDateTime createTime) { this.createTime = createTime; }
    public Integer getVersion() { return version; }
    public void setVersion(Integer version) { this.version = version; }
    public boolean isVoided() { return voided; }
    public String getVoidReason() { return voidReason; }
    public Long getVoidedBy() { return voidedBy; }
    public LocalDateTime getVoidTime() { return voidTime; }
}
