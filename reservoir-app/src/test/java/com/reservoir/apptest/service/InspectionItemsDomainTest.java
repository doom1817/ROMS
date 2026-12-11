package com.reservoir.apptest.service;

import com.reservoir.domain.inspection.model.valobj.InspectionItems;
import com.reservoir.types.exception.BusinessException;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 巡检检查清单领域规则单测：状态推导优先级与入参校验。
 *
 * @author kdoom
 */
class InspectionItemsDomainTest {

    @Test
    void shouldDeriveNormalWhenAllItemsNormal() {
        assertEquals("正常", InspectionItems.deriveStatus(List.of("正常", "正常")));
    }

    @Test
    void shouldDeriveAbnormalTakingPriorityOverUnchecked() {
        // 异常优先级最高：哪怕还有无法检查的部位，整体也必须是异常
        assertEquals("异常", InspectionItems.deriveStatus(List.of("无法检查", "异常", "正常")));
    }

    @Test
    void shouldDeriveUncheckedWhenNoAbnormal() {
        assertEquals("无法检查", InspectionItems.deriveStatus(List.of("正常", "无法检查")));
    }

    @Test
    void shouldReturnNullWhenNoItems() {
        assertNull(InspectionItems.deriveStatus(null));
        assertNull(InspectionItems.deriveStatus(List.of()));
    }

    @Test
    void shouldRejectMismatchedSize() {
        BusinessException e = assertThrows(BusinessException.class,
                () -> InspectionItems.validate(List.of("坝体坝坡"), List.of()));
        assertTrue(e.getMessage().contains("数量不一致"));
    }

    @Test
    void shouldRejectOverFourItems() {
        BusinessException e = assertThrows(BusinessException.class,
                () -> InspectionItems.validate(
                        List.of("坝体坝坡", "泄水建筑物", "库岸边坡", "周边排水通道", "坝体坝坡"),
                        List.of("正常", "正常", "正常", "正常", "正常")));
        assertTrue(e.getMessage().contains("最多 4 项"));
    }

    @Test
    void shouldRejectUnknownItemTypeAndDuplicate() {
        BusinessException unknown = assertThrows(BusinessException.class,
                () -> InspectionItems.validate(List.of("大坝"), List.of("正常")));
        assertTrue(unknown.getMessage().contains("检查对象只允许"));

        BusinessException dup = assertThrows(BusinessException.class,
                () -> InspectionItems.validate(List.of("坝体坝坡", "坝体坝坡"), List.of("正常", "异常")));
        assertTrue(dup.getMessage().contains("重复"));
    }

    @Test
    void shouldRejectUnknownResult() {
        BusinessException e = assertThrows(BusinessException.class,
                () -> InspectionItems.validate(List.of("坝体坝坡"), List.of("基本正常")));
        assertTrue(e.getMessage().contains("正常、异常、无法检查"));
    }

    @Test
    void shouldNormalizeWhitespace() {
        List<String> normalized = InspectionItems.validate(
                List.of(" 坝体坝坡 "), List.of(" 异常 "));
        assertEquals(List.of("异常"), normalized);
    }

    @Test
    void shouldRejectInconsistentDeclaredStatus() {
        BusinessException e = assertThrows(BusinessException.class,
                () -> InspectionItems.requireConsistent("正常", List.of("正常", "异常")));
        assertTrue(e.getMessage().contains("按检查项应为「异常」"));

        // 显式状态与推导一致时通过
        InspectionItems.requireConsistent("异常", List.of("正常", "异常"));
        // 未显式指定状态时不校验
        InspectionItems.requireConsistent(null, List.of("异常"));
        InspectionItems.requireConsistent("  ", List.of("异常"));
    }
}
