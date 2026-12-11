package com.reservoir.infrastructure.dao.po;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDate;
import java.time.LocalDateTime;
import lombok.Data;

/**
 * EquipmentPO，对应表 equipment_info，字段与旧工程 EquipmentInfo 完全一致。
 *
 * <p>仅负责数据库列映射，不含任何业务规则；与领域实体之间的转换由
 * infrastructure 的仓储实现完成。改进方案新增列（version、voided、
 * 隐患四态字段等）在对应开发阶段随 schema.sql 一并补齐，此处不提前声明，
 * 以免在当前数据库上出现 Unknown column。
 */
@Data
@TableName("equipment_info")
public class EquipmentPO {
    @TableId(type = IdType.AUTO)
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
}
