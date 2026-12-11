package com.reservoir.domain.monitor.model.valobj;

import java.util.List;

/**
 * CSV 导入的逐行校验结果。
 *
 * <p>校验是纯规则：给定一行字段与水库名称字典，返回"这一行是否成立、成立时得到什么、不成立时原因是什么"。
 * 不做任何查询与写库，命中与否由应用层用 {@code reservoirIdByName} 提供。</p>
 *
 * @param monitorData  校验通过时的监测数据（id 尚未赋值），失败时为 null
 * @param errorMessage 失败原因（中文，直接展示给用户），成功时为 null
 * @param overThreshold 该行是否达到任一警戒阈值（水位或雨量），仅用于导入后的二次确认提示
 * @author kdoom
 */
public record ImportRowResult(MonitorDataLine monitorData, String errorMessage, boolean overThreshold) {

    public boolean success() {
        return monitorData != null;
    }

    public static ImportRowResult ok(MonitorDataLine line, boolean overThreshold) {
        return new ImportRowResult(line, null, overThreshold);
    }

    public static ImportRowResult fail(String message) {
        return new ImportRowResult(null, message, false);
    }

    /**
     * 一行的原始取值。放在这里是因为校验结果需要携带它，且它不属于任何持久化实体。
     *
     * @param reservoirName 水库名称（已 trim，未解析成 id）
     * @param monitorTimeText 监测时间原文（未解析）
     * @param waterLevelText 水位原文
     * @param rainfallText 雨量原文
     * @param storageCapacityText 库容原文
     * @param dataSource 数据来源（已 trim，可能为空）
     * @param remark 备注（已 trim，可能为空）
     */
    public record MonitorDataLine(String reservoirName, String monitorTimeText,
                                  String waterLevelText, String rainfallText,
                                  String storageCapacityText, String dataSource, String remark) {
        public static MonitorDataLine of(List<String> cells) {
            return new MonitorDataLine(cell(cells, 0), cell(cells, 1), cell(cells, 2),
                    cell(cells, 3), cell(cells, 4), cell(cells, 5), cell(cells, 6));
        }

        private static String cell(List<String> cells, int index) {
            if (index >= cells.size()) {
                return "";
            }
            String value = cells.get(index);
            return value == null ? "" : value.trim();
        }
    }
}
