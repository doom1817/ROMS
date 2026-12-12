package com.reservoir.api.dto;

import jakarta.validation.constraints.NotBlank;
import java.util.List;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PastOrPresent;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;

/**
 * 新增设备请求，运行状态默认"正常"，允许值见状态字典（docs/design/后端设计.md §6）。
 *
 * @author kdoom
 */
public record EquipmentCreateRequest(
        @NotNull(message = "所属水库不能为空")
        Long reservoirId,
        @NotBlank(message = "设备名称不能为空")
        @Size(max = 100, message = "设备名称不能超过100字")
        String equipmentName,
        @Size(max = 50, message = "设备类型不能超过50字")
        String equipmentType,
        @Size(max = 200, message = "安装位置不能超过200字")
        String location,
        String status,
        @PastOrPresent(message = "购置日期不能晚于当天")
        LocalDate purchaseDate,
        @PastOrPresent(message = "最近维护日期不能晚于当天")
        LocalDate lastMaintenanceDate,
        @Size(max = 500, message = "描述不能超过500字")
        String description,
        List<Long> attachmentIds) {
}
