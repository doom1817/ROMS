package com.reservoir.infrastructure.dao.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.reservoir.infrastructure.dao.po.MonitorDataPO;
import java.util.Map;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;

/**
 * MonitorData 数据访问接口，泛型为 MonitorDataPO。
 * 由启动类 @MapperScan("com.reservoir.infrastructure.dao.mapper") 统一注册。
 */
@Mapper
public interface MonitorDataMapper extends BaseMapper<MonitorDataPO> {
    /** 按水库统计监测条数、最高水位、平均雨量；统计口径排除作废数据（P1a）。 */
    @Select("SELECT COUNT(*) AS dataCount, COALESCE(MAX(water_level), 0) AS maxWaterLevel, "
            + "COALESCE(AVG(rainfall), 0) AS averageRainfall FROM monitor_data "
            + "WHERE reservoir_id = #{reservoirId} AND voided = 0")
    Map<String, Object> statistics(Long reservoirId);
}
