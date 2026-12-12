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
 * <p>判定口径（支持单级与二级水位阈值）：
 * <ul>
 *   <li>配置了保证水位（二级阈值）时：水位 ≥ 保证水位 → 严重；警戒水位 ≤ 水位 &lt; 保证水位 → 一般；</li>
 *   <li>未配置保证水位（单级阈值）时：水位 ≥ 警戒水位 → 严重（兼容既有口径）；</li>
 *   <li>雨量 ≥ 预警雨量 → 雨量预警，等级"一般"；</li>
 *   <li>两项同时越限则生成两条；阈值为空表示该通道不判定。</li>
 * </ul>
 */
public final class WarningRule {

    private WarningRule() {
    }

    /** 单级阈值兼容入口 */
    public static List<WarningEntity> evaluate(MonitorDataEntity data,
                                               BigDecimal warningWaterLevel,
                                               BigDecimal warningRainfall) {
        return evaluate(data, warningWaterLevel, null, warningRainfall);
    }

    /** 二级阈值入口：支持可选保证水位（guaranteeWaterLevel）分级判定 */
    public static List<WarningEntity> evaluate(MonitorDataEntity data,
                                               BigDecimal warningWaterLevel,
                                               BigDecimal guaranteeWaterLevel,
                                               BigDecimal warningRainfall) {
        List<WarningEntity> result = new ArrayList<>(2);
        evaluateWaterLevel(result, data, warningWaterLevel, guaranteeWaterLevel);
        addIfExceeds(result, data, data.getRainfall(), warningRainfall,
                DictEnums.WarningType.RAINFALL, DictEnums.WarningLevel.GENERAL, "雨量达到预警雨量");
        return result;
    }

    private static void evaluateWaterLevel(List<WarningEntity> bucket, MonitorDataEntity data,
                                           BigDecimal warningWaterLevel, BigDecimal guaranteeWaterLevel) {
        BigDecimal value = data.getWaterLevel();
        if (value == null) {
            return;
        }
        if (guaranteeWaterLevel != null && value.compareTo(guaranteeWaterLevel) >= 0) {
            String extra = warningWaterLevel != null ? "（警戒水位 " + warningWaterLevel + "）" : "";
            bucket.add(new WarningEntity(
                    data.getReservoirId(),
                    data.getId(),
                    DictEnums.WarningType.WATER_LEVEL.getCode(),
                    value,
                    guaranteeWaterLevel,
                    DictEnums.WarningLevel.SEVERE.getCode(),
                    "水位达到保证水位，当前值 " + value + "，保证水位 " + guaranteeWaterLevel + extra));
            return;
        }
        if (warningWaterLevel != null && value.compareTo(warningWaterLevel) >= 0) {
            // 配了保证水位则警戒段判为“一般”（保证段才判“严重”）；未配保证水位保持原有“严重”口径
            DictEnums.WarningLevel level = guaranteeWaterLevel != null
                    ? DictEnums.WarningLevel.GENERAL
                    : DictEnums.WarningLevel.SEVERE;
            bucket.add(new WarningEntity(
                    data.getReservoirId(),
                    data.getId(),
                    DictEnums.WarningType.WATER_LEVEL.getCode(),
                    value,
                    warningWaterLevel,
                    level.getCode(),
                    "水位达到警戒水位，当前值 " + value + "，阈值 " + warningWaterLevel));
        }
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
