package com.reservoir.api.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import java.util.List;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.PastOrPresent;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 登记设备维修记录请求；维修时间不填默认当前时间。
 * 维修人员为文本（外部维修人员可能不是系统用户），费用可为空但不可为负。
 *
 * @author kdoom
 */
public record EquipmentMaintenanceCreateRequest(
        @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
        @PastOrPresent(message = "维修时间不能晚于当前时间")
        LocalDateTime maintenanceTime,
        @NotBlank(message = "维修内容不能为空")
        @Size(max = 500, message = "维修内容不能超过500字")
        String maintenanceContent,
        @Size(max = 100, message = "维修人员不能超过100字")
        String maintenancePerson,
        @DecimalMin(value = "0", message = "维修费用不能为负数")
        BigDecimal maintenanceCost,
        @Size(max = 500, message = "备注不能超过500字")
        String remark,
        List<Long> attachmentIds) {
}
