package com.reservoir.infrastructure.dao.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.reservoir.infrastructure.dao.po.MaintenancePO;
import org.apache.ibatis.annotations.Mapper;

/**
 * EquipmentMaintenanceRecord 数据访问接口，泛型为 MaintenancePO。
 * 由启动类 @MapperScan("com.reservoir.infrastructure.dao.mapper") 统一注册。
 */
@Mapper
public interface MaintenanceMapper extends BaseMapper<MaintenancePO> {}
