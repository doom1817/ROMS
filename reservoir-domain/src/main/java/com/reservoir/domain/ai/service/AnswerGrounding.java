package com.reservoir.domain.ai.service;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 智能问答的防幻觉校验：模型输出里的数字必须能在函数返回的事实里找到出处。
 *
 * <p>大模型最容易在数值上犯错——把 12.34 说成 12.4、把坡度正负说反、把两个时刻的水位
 * 自己减一遍得出"上涨 0.8 米"。这类错误在水利场景里比"答不上来"严重得多。
 * 因此这里不做语义判断（本来也无从判断对错），只做一件事：<b>把答案里出现的数字逐个拿去
 * 事实池比对，找不到出处就判为不可信</b>，交由上层换成"请以系统数据为准"的兜底回答。</p>
 *
 * <p>口径细节：</p>
 * <ul>
 *   <li>按数值相等比对而非字符串相等，12.30 与 12.3 视为相同；</li>
 *   <li>整数允许命中某个事实的整数部分（事实有 12.3 时，"12" 放行），中文叙述常省略小数；</li>
 *   <li>日期与年份属于"日历数字"，先剔除再扫，否则"2026年12月12日"会被误杀；</li>
 *   <li>一个函数都没调用却给出了数字，等同于凭空生成，整段判不可信。</li>
 * </ul>
 */
public final class AnswerGrounding {

    /** 日期/时间片段：先整体剔除，避免年月日时分秒被当成业务数值 */
    private static final Pattern DATETIME_FRAGMENT = Pattern.compile(
            "\\d{4}\\s*[-/年]\\s*\\d{1,2}(\\s*[-/月]\\s*\\d{1,2}\\s*日?)?"
                    + "([\\sT]*\\d{1,2}:\\d{2}(:\\d{2})?)?"
                    + "|\\d{1,2}\\s*月\\s*\\d{1,2}\\s*日"
                    + "|\\d{1,2}:\\d{2}(:\\d{2})?");

    /** 抓答案里的数字：可选负号 + 数字 + 可选小数 */
    private static final Pattern NUMBER = Pattern.compile("-?\\d+(?:\\.\\d+)?");

    private AnswerGrounding() {
    }

    /**
     * 从函数返回的事实里抽取所有允许出现的数值。
     *
     * @param facts 函数返回的结构化事实（Map/List/数字/字符串混排）
     * @return 事实池，只含真实出现过的数值
     */
    public static Set<BigDecimal> collectFacts(Object facts) {
        Set<BigDecimal> pool = new LinkedHashSet<>();
        harvest(facts, pool);
        return pool;
    }

    /**
     * 校验答案是否可采信。
     *
     * @param answer    模型输出
     * @param factPool  {@link #collectFacts(Object)} 的结果
     * @param calledAny 本次是否调用过至少一个函数
     * @return 找不到出处的数字；为空表示通过
     */
    public static List<String> findUnsupportedNumbers(String answer, Set<BigDecimal> factPool,
                                                      boolean calledAny) {
        if (answer == null || answer.isBlank()) {
            return List.of();
        }
        String scanned = DATETIME_FRAGMENT.matcher(answer).replaceAll(" ");

        List<String> unsupported = new ArrayList<>();
        Matcher matcher = NUMBER.matcher(scanned);
        while (matcher.find()) {
            String token = matcher.group();
            if (!isSupported(new BigDecimal(token), factPool)) {
                unsupported.add(token);
            }
        }
        if (!calledAny && !unsupported.isEmpty()) {
            // 没查数据就报数字，整段都不可信
            return List.of("未调用任何数据函数却给出了数值");
        }
        return unsupported;
    }

    /** 数值相等，或整数是某个事实值的整数部分（中文常省略小数） */
    private static boolean isSupported(BigDecimal value, Set<BigDecimal> pool) {
        for (BigDecimal fact : pool) {
            if (fact.compareTo(value) == 0) {
                return true;
            }
            // 只对整数放宽：事实 12.3 可以支撑答案里的"12"，反之不成立
            if (value.scale() <= 0 && fact.intValue() == value.intValue()
                    && fact.abs().compareTo(value.abs()) >= 0) {
                return true;
            }
        }
        return false;
    }

    private static void harvest(Object node, Set<BigDecimal> pool) {
        if (node == null || node instanceof Boolean) {
            return;
        }
        if (node instanceof BigDecimal decimal) {
            pool.add(decimal);
            return;
        }
        if (node instanceof Number number) {
            pool.add(new BigDecimal(number.toString()));
            return;
        }
        if (node instanceof CharSequence text) {
            // 字符串里含的数值也算事实，例如"水位 12.3 米"
            Matcher matcher = DATETIME_FRAGMENT.matcher(text);
            String stripped = matcher.replaceAll(" ");
            Matcher numbers = NUMBER.matcher(stripped);
            while (numbers.find()) {
                pool.add(new BigDecimal(numbers.group()));
            }
            return;
        }
        if (node instanceof Iterable<?> list) {
            for (Object child : list) {
                harvest(child, pool);
            }
            return;
        }
        if (node instanceof java.util.Map<?, ?> map) {
            for (Object child : map.values()) {
                harvest(child, pool);
            }
        }
    }
}
