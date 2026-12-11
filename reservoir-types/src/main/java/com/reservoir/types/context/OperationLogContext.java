package com.reservoir.types.context;

import java.util.ArrayList;
import java.util.List;

/**
 * 操作日志变更摘要收集器（P3）。业务代码在方法体里调用 {@link #record} 追加"字段 旧值→新值"，
 * 由切面在方法成功后统一取出写入 detail 列，随后清理。
 *
 * <p>与 {@link CurrentUser} 同样基于 ThreadLocal，使用后必须清理；切面在 finally 中调用
 * {@link #clear()}，业务代码无需关心。
 */
public final class OperationLogContext {

    /** detail 列上限 500 字符，留一点余量给"…等 N 项" */
    private static final int MAX_DETAIL_LENGTH = 480;

    private static final ThreadLocal<List<String>> HOLDER = new ThreadLocal<>();

    private OperationLogContext() {
    }

    /** 记录一项变更，格式由调用方决定，建议"字段 旧值→新值"；null 值统一显示为"-" */
    public static void record(String field, Object before, Object after) {
        if (field == null || field.isBlank()) {
            return;
        }
        String text = field + " " + display(before) + "→" + display(after);
        collector().add(text);
    }

    /** 追加已拼好的整句摘要，用于不是字段级变更的场景（如"由 处理中 变更为 已处理"） */
    public static void append(String text) {
        if (text == null || text.isBlank()) {
            return;
        }
        collector().add(text);
    }

    /** 取出并拼接摘要；超长时截断并注明省略项数。切面写入日志后应调用 clear() */
    public static String drain() {
        List<String> items = HOLDER.get();
        if (items == null || items.isEmpty()) {
            return null;
        }
        StringBuilder sb = new StringBuilder();
        int kept = 0;
        for (String item : items) {
            String next = kept == 0 ? item : "；" + item;
            if (sb.length() + next.length() > MAX_DETAIL_LENGTH) {
                break;
            }
            sb.append(next);
            kept++;
        }
        if (kept < items.size()) {
            sb.append("…等 ").append(items.size()).append(" 项");
        }
        return setLengthEpisode(sb);
    }

    public static void clear() {
        HOLDER.remove();
    }

    /** 避免单个 id 极长导致 detail 超列宽：用 StringBuilder 回退保证不超过上限 */
    private static String setLengthEpisode(StringBuilder sb) {
        return sb.length() <= MAX_DETAIL_LENGTH ? sb.toString() : sb.substring(0, MAX_DETAIL_LENGTH);
    }

    private static List<String> collector() {
        List<String> items = HOLDER.get();
        if (items == null) {
            items = new ArrayList<>();
            HOLDER.set(items);
        }
        return items;
    }

    private static String display(Object value) {
        if (value == null) {
            return "-";
        }
        String text = String.valueOf(value).trim();
        return text.isEmpty() ? "-" : text;
    }
}
