package com.reservoir.apptest.service;

import com.reservoir.domain.ai.service.AnswerGrounding;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 防幻觉校验单测：答案里的数字必须能在事实池里找到出处。
 *
 * @author kdoom
 */
class AnswerGroundingDomainTest {

    private Set<BigDecimal> poolOf(Object facts) {
        return AnswerGrounding.collectFacts(facts);
    }

    @Test
    void shouldCollectNumbersFromMixedStructures() {
        Map<String, Object> facts = Map.of(
                "水位", new BigDecimal("12.34"),
                "条数", 5,
                "数据", List.of(Map.of("雨量", new BigDecimal("3.5")),
                        Map.of("雨量", new BigDecimal("0.0"))),
                "说明", "最新时间 2026-12-12 08:00:00");
        Set<BigDecimal> pool = poolOf(facts);
        assertTrue(pool.contains(new BigDecimal("12.34")));
        assertTrue(pool.contains(new BigDecimal("5")));
        assertTrue(pool.contains(new BigDecimal("3.5")));
        // BigDecimal.equals 比较 scale，0.0 与 0 不相等，需按数值比对
        assertTrue(pool.stream().anyMatch(v -> v.compareTo(BigDecimal.ZERO) == 0));
        // 日期不应被当成业务数值进池
        assertFalse(pool.contains(new BigDecimal("2026")));
        assertFalse(pool.contains(new BigDecimal("8")));
    }

    @Test
    void shouldAcceptNumbersThatExistInFacts() {
        Set<BigDecimal> pool = poolOf(Map.of("水位", new BigDecimal("12.34"), "阈值", 13));
        List<String> bad = AnswerGrounding.findUnsupportedNumbers(
                "当前水位 12.34 米，低于汛限水位 13 米。", pool, true);
        assertTrue(bad.isEmpty());
    }

    @Test
    void shouldRejectInventedNumber() {
        Set<BigDecimal> pool = poolOf(Map.of("水位", new BigDecimal("12.34")));
        // 12.4 是模型自己四舍五入出来的，事实里没有
        List<String> bad = AnswerGrounding.findUnsupportedNumbers(
                "当前水位约 12.4 米。", pool, true);
        assertEquals(List.of("12.4"), bad);
    }

    @Test
    void shouldRejectSelfComputedDifference() {
        Set<BigDecimal> pool = poolOf(List.of(
                Map.of("水位", new BigDecimal("12.34")),
                Map.of("水位", new BigDecimal("11.50"))));
        // 0.84 是模型自己减出来的，两个原始值都有出处但差值没有
        List<String> bad = AnswerGrounding.findUnsupportedNumbers(
                "水位已上涨 0.84 米。", pool, true);
        assertEquals(List.of("0.84"), bad);
    }

    @Test
    void shouldAllowIntegerPrefixOfFact() {
        Set<BigDecimal> pool = poolOf(Map.of("水位", new BigDecimal("12.34")));
        // 中文叙述常省略小数，12 可放行
        assertTrue(AnswerGrounding.findUnsupportedNumbers("水位 12 米左右", pool, true).isEmpty());
    }

    @Test
    void shouldNotAllowRoundedUpInteger() {
        Set<BigDecimal> pool = poolOf(Map.of("水位", new BigDecimal("12.34")));
        // 13 不是 12.34 的整数部分，属于四舍五入编造
        assertEquals(List.of("13"),
                AnswerGrounding.findUnsupportedNumbers("水位约 13 米", pool, true));
    }

    @Test
    void shouldIgnoreCalendarNumbers() {
        Set<BigDecimal> pool = poolOf(Map.of("水位", new BigDecimal("12.34")));
        // 日期、时间被整体剔除，不应触发拦截
        List<String> bad = AnswerGrounding.findUnsupportedNumbers(
                "2026年12月12日 08:30 的记录显示水位 12.34 米。", pool, true);
        assertTrue(bad.isEmpty(), "误杀：" + bad);
    }

    @Test
    void shouldRejectAnyNumberWhenNoFunctionCalled() {
        List<String> bad = AnswerGrounding.findUnsupportedNumbers(
                "当前水位 12.34 米。", Set.of(), false);
        assertEquals(List.of("未调用任何数据函数却给出了数值"), bad);
    }

    @Test
    void shouldPassPureTextAnswer() {
        // 纯文字回答不含数字，无需出处
        assertTrue(AnswerGrounding.findUnsupportedNumbers(
                "当前未查到相关数据，请到监测数据页面查看。", Set.of(), false).isEmpty());
    }

    @Test
    void shouldTreatSameValueDifferentScale() {
        Set<BigDecimal> pool = poolOf(Map.of("水位", new BigDecimal("12.3")));
        // 12.30 与 12.3 数值相等，视为同一事实
        assertTrue(AnswerGrounding.findUnsupportedNumbers("水位 12.30 米", pool, true).isEmpty());
    }
}
