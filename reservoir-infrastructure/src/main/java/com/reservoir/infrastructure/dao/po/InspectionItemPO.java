package com.reservoir.infrastructure.dao.po;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

/**
 * InspectionItemPO，对应表 inspection_item（改进方案 P5）。
 *
 * <p>一条巡检记录对应若干检查项，检查项只随主记录整体替换，不单独维护状态流转。</p>
 */
@Data
@TableName("inspection_item")
public class InspectionItemPO {
    @TableId(type = IdType.AUTO)
    private Long id;

    private Long inspectionId;

    /** 检查对象类型：坝体坝坡 / 泄水建筑物 / 库岸边坡 / 周边排水通道 */
    private String itemType;

    /** 检查结果：正常 / 异常 / 无法检查 */
    private String result;

    /** 具体部位，例如"大坝背水坡左侧" */
    private String location;

    private String description;
}
