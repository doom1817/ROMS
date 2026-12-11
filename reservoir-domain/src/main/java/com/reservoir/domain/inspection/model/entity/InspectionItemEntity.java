package com.reservoir.domain.inspection.model.entity;



/** InspectionItemEntity 领域实体，纯 POJO，不带 ORM 注解。 */
public class InspectionItemEntity {
    private Long id;
    private Long inspectionId;
    private String itemType;
    private String result;
    private String location;
    private String description;
    private Integer version;
    private boolean voided;

    public InspectionItemEntity() {}

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getInspectionId() { return inspectionId; }
    public void setInspectionId(Long inspectionId) { this.inspectionId = inspectionId; }
    public String getItemType() { return itemType; }
    public void setItemType(String itemType) { this.itemType = itemType; }
    public String getResult() { return result; }
    public void setResult(String result) { this.result = result; }
    public String getLocation() { return location; }
    public void setLocation(String location) { this.location = location; }
    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }
    public Integer getVersion() { return version; }
    public void setVersion(Integer version) { this.version = version; }
    public boolean isVoided() { return voided; }
    public void setVoided(boolean voided) { this.voided = voided; }
}
