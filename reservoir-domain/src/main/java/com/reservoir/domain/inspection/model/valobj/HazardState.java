package com.reservoir.domain.inspection.model.valobj;

import com.reservoir.domain.inspection.model.entity.HazardEntity;
import com.reservoir.types.exception.BusinessException;

/**
 * 隐患状态模式接口。四个状态各自回答：能否流转、流转后写什么。
 * 取代原 HazardServiceImpl 里散落的 if-else 与 ALLOWED_TRANSITIONS Map。
 */
public interface HazardState {

    String code();

    /** 是否允许流转到目标状态 */
    default boolean canTransitTo(String target) {
        return false;
    }

    /** 进入目标状态时写入字段，由目标状态实现 */
    default void onEnter(HazardEntity hazard, Long operatorId, String result) {
        throw new BusinessException(400, "非法状态流转：" + code());
    }
}
