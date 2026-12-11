package com.reservoir.domain.monitor.service;

import com.reservoir.domain.monitor.model.entity.MonitorDataEntity;
import com.reservoir.domain.monitor.model.entity.WarningEntity;
import com.reservoir.types.enums.DictEnums;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

/**
 * 阈值判警规则。纯领域规则，不依赖 Spring、不触碰仓储，可独立单元测试。
 *
 * <p>判定口径（与旧实现一致）：
 * <ul>
 *   <li>水位 ≥ 警戒水位 → 水位预警，等级"严重"</li>
 *   <li>雨量 ≥ 预警雨量 → 雨量预警，等级"一般"</li>
 *   <li>两项同时越限则生成两条；阈值为空表示该水库未配置，该通道不判定</li>
 * </ul>
 */
public final class WarningRule {

    private WarningRule() {
    }

    public static List<WarningEntity> evaluate(MonitorDataEntity data,
                                               BigDecimal warningWaterLevel,
                                               BigDecimal warningRainfall) {
        List<WarningEntity> result = new ArrayList<>(2);
        addIfExceeds(result, data, data.getWaterLevel(), warningWaterLevel,
                DictEnums.WarningType.WATER_LEVEL, DictEnums.WarningLevel.SEVERE, "水位达到警戒水位");
        addIfExceeds(result, data, data.getRainfall(), warningRainfall,
                DictEnums.WarningType.RAINFALL, DictEnums.WarningLevel.GENERAL, "雨量达到预警雨量");
        return result;
    }

    private static void addIfExceeds(List<WarningEntity> bucket, MonitorDataEntity data,
                                     BigDecimal value, BigDecimal threshold,
                                     DictEnums.WarningType type, DictEnums.WarningLevel level,
                                     String description) {
        if (value == null || threshold == null || value.compareTo(threshold) < 0) {
            return;
        }
        bucket.add(new WarningEntity(
                data.getReservoirId(),
                data.getId(),
                type.getCode(),
                value,
                threshold,
                level.getCode(),
                description + "，当前值 " + value + "，阈值 " + threshold));
    }
}
