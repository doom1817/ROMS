package com.reservoir.api.dto;

/**
 * 水库下拉选项，供监测数据、预警等页面选择水库。
 *
 * @author kdoom
 */
public record ReservoirOption(Long id, String reservoirName) {
}
