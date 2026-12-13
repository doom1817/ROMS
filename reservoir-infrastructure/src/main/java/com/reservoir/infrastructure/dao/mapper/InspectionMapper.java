package com.reservoir.infrastructure.dao.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.reservoir.infrastructure.dao.po.InspectionPO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * InspectionRecord 数据访问接口，泛型为 InspectionPO。
 * 由启动类 @MapperScan("com.reservoir.infrastructure.dao.mapper") 统一注册。
 */
@Mapper
public interface InspectionMapper extends BaseMapper<InspectionPO> {

    @Select("""
            SELECT DISTINCT r.*
            FROM inspection_record r
            INNER JOIN inspection_item i ON i.inspection_id = r.id
            WHERE r.voided = 0
              AND r.reservoir_id = #{reservoirId}
              AND i.item_type = #{itemType}
              AND (#{inspectorId} IS NULL OR r.inspector_id = #{inspectorId})
            ORDER BY r.inspection_time DESC, r.id DESC
            LIMIT #{limit}
            """)
    List<InspectionPO> selectRecentByReservoirAndItemType(@Param("reservoirId") Long reservoirId,
                                                          @Param("itemType") String itemType,
                                                          @Param("inspectorId") Long inspectorId,
                                                          @Param("limit") int limit);
}
