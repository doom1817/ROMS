package com.reservoir.domain.ai.model.valobj;

import java.util.List;

/**
 * 智能问答可调用的服务端函数清单。
 *
 * <p>这是 function calling 的边界：模型只能通过这几个函数拿数据，不能自己编数字。
 * 函数名、说明和参数声明集中在这里，应用层据此生成 tools 定义、路由调用，
 * 测试也可以直接断言"清单里没有危险的写操作"。</p>
 */
public final class AiFunctions {

    /** 查询指定水库的当前运行概况：最新水位、雨量、数据时间、预警与隐患在办数量 */
    public static final String RESERVOIR_OVERVIEW = "get_reservoir_overview";

    /** 查询最近一段时间的监测数据明细 */
    public static final String RECENT_MONITOR_DATA = "get_recent_monitor_data";

    /** 水位趋势与外推，直接复用 P0 的趋势算法 */
    public static final String TREND_HINT = "get_trend_hint";

    /** 预警列表 */
    public static final String ACTIVE_WARNINGS = "get_active_warnings";

    /** 隐患列表 */
    public static final String OPEN_HAZARDS = "get_open_hazards";

    /** 近期巡检记录与异常统计（P2-2） */
    public static final String RECENT_INSPECTIONS = "get_recent_inspections";

    /** 设备运行状态与异常设备清单（P2-2） */
    public static final String EQUIPMENT_STATUS = "get_equipment_status";

    /**
     * 全部函数按此顺序出现在 tools 声明里。顺序对应常见问法：
     * "现在怎么样" → "最近数据" → "趋势如何" → "有什么预警" → "有什么隐患" → "巡检情况" → "设备状态"。
     */
    public static final List<String> ALL = List.of(
            RESERVOIR_OVERVIEW, RECENT_MONITOR_DATA, TREND_HINT, ACTIVE_WARNINGS,
            OPEN_HAZARDS, RECENT_INSPECTIONS, EQUIPMENT_STATUS);

    /**
     * 只读白名单。这些函数不写库、不触发任何状态流转，
     * 因此问答能力天然不会污染业务数据——这是允许 AI 读内部数据的底线。
     */
    public static final List<String> READ_ONLY = ALL;

    private AiFunctions() {
    }

    public static boolean isKnown(String name) {
        return name != null && ALL.contains(name);
    }
}
