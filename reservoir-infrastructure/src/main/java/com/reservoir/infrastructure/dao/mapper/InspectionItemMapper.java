package com.reservoir.infrastructure.dao.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.reservoir.infrastructure.dao.po.InspectionItemPO;
import org.apache.ibatis.annotations.Mapper;

/**
 * InspectionItem 数据访问接口，泛型为 InspectionItemPO。
 * 由启动类 @MapperScan("com.reservoir.infrastructure.dao.mapper") 统一注册。
 */
@Mapper
public interface InspectionItemMapper extends BaseMapper<InspectionItemPO> {}
