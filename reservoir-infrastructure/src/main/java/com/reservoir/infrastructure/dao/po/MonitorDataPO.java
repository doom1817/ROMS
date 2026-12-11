package com.reservoir.infrastructure.dao.po;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.annotation.Version;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import lombok.Data;

/**
 * MonitorDataPO，对应表 monitor_data，字段与旧工程 MonitorData 完全一致。
 *
 * <p>仅负责数据库列映射，不含任何业务规则；与领域实体之间的转换由
 * infrastructure 的仓储实现完成。改进方案新增列（version、voided、
 * 隐患四态字段等）在对应开发阶段随 schema.sql 一并补齐，此处不提前声明，
 * 以免在当前数据库上出现 Unknown column。
 */
@Data
@TableName("monitor_data")
public class MonitorDataPO {
    @TableId(type = IdType.AUTO)
    private Long id;

    private Long reservoirId;

    private LocalDateTime monitorTime;

    private BigDecimal waterLevel;

    private BigDecimal rainfall;

    private BigDecimal storageCapacity;

    private String dataSource;

    private String remark;

    private LocalDateTime createTime;

    @Version
    private Integer version;

    private Boolean voided;

    private String voidReason;

    private Long voidedBy;

    private LocalDateTime voidTime;
}
