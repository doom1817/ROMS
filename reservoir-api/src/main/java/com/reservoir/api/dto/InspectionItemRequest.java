package com.reservoir.api.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 巡检检查项入参，随巡检主记录一并提交，不支持单独增删改。
 *
 * <p>取值合法性（对象属四类之一且不重复、结果属三种之一）由领域规则
 * {@code InspectionItems.validate} 统一校验，不在此处用注解重复表达，
 * 避免注解与领域规则两处口径不一致。</p>
 *
 * @author kdoom
 */
public record InspectionItemRequest(
        @NotBlank(message = "检查对象不能为空")
        String itemType,
        @NotBlank(message = "检查结果不能为空")
        String result,
        @Size(max = 200, message = "检查部位不能超过200字")
        String location,
        @Size(max = 300, message = "检查说明不能超过300字")
        String description) {
}
