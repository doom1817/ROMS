package com.reservoir.domain.monitor.service;

import com.reservoir.domain.monitor.model.valobj.ImportRowResult;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;
import java.util.List;
import java.util.Map;

/**
 * 监测数据导入的模板定义与逐行校验规则。纯领域规则，不依赖 Spring、不触仓储。
 *
 * <p>模板采用易读中文表头（7 列），顺序固定；导出在相同 7 列基础上末尾附带只读「监测状态」列，
 * 导入时自动兼容 7 列中文模板、8 列导出文件（忽略末尾状态列）以及旧版 7 列英文表头，
 * 因此“导出 → 修改 → 导回”可直接闭环。</p>
 *
 * <p>行级错误共 7 类：
 * <ol>
 *   <li>水库名为空 / 水库不存在（名称必须与库中完全一致，不做模糊匹配，避免导错库）；</li>
 *   <li>时间格式错误（严格 {@code uuuu-MM-dd HH:mm:ss}，拒绝 2026-02-30 这类日历上不存在的日期）；</li>
 *   <li>时间晚于当前（监测数据是已发生的观测值）；</li>
 *   <li>数值为负；</li>
 *   <li>监测值全为空（与手工录入同一条业务规则）；</li>
 *   <li>列数与表头不符；</li>
 *   <li>与库中已有记录重复（按 reservoir_id + monitor_time 判重，由应用层执行判重后回填）。</li>
 * </ol>
 */
public final class MonitorCsvTemplate {

    /** 导入模板标准中文表头（7 列，顺序即文件列序：基础标识 → 水文指标 → 记录说明） */
    public static final List<String> HEADER = List.of(
            "水库名称", "监测时间", "水位(m)", "雨量(mm)",
            "库容(万m³)", "数据来源", "备注");

    /** 导出文件中文表头（8 列，在前 7 列基础上补充只读「监测状态」，便于人工阅览） */
    public static final List<String> EXPORT_HEADER = List.of(
            "水库名称", "监测时间", "水位(m)", "雨量(mm)",
            "库容(万m³)", "数据来源", "备注", "监测状态");

    /** 旧版英文表头（仅导入向后兼容，不再用于导出和模板下载） */
    public static final List<String> LEGACY_HEADER = List.of(
            "reservoirName", "monitorTime", "waterLevel", "rainfall",
            "storageCapacity", "dataSource", "remark");

    /** 单文件上限 5MB，超限整单拒绝而不是静默截断 */
    public static final long MAX_FILE_SIZE = 5L * 1024 * 1024;

    /** 单次数据行上限，不含表头 */
    public static final int MAX_ROWS = 2000;

    /** 数据来源留空时的默认值，便于日后区分"手工录入"与"模板导入" */
    public static final String DEFAULT_DATA_SOURCE = "模板导入";

    public static final int MAX_DATA_SOURCE_LENGTH = 30;
    public static final int MAX_REMARK_LENGTH = 200;

    /** STRICT 下必须用 uuuu 而非 yyyy，否则 2026-02-30 会被宽松解析成 2026-02-28 */
    private static final DateTimeFormatter TIME_FORMATTER =
            DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm:ss").withResolverStyle(ResolverStyle.STRICT);

    private MonitorCsvTemplate() {
    }

    public static String formatTime(LocalDateTime time) {
        return time == null ? "" : TIME_FORMATTER.format(time);
    }

    /** 解析 {@code uuuu-MM-dd HH:mm:ss}，严格模式；格式不合法时抛 {@link DateTimeParseException} */
    public static LocalDateTime parseTime(String text) {
        return LocalDateTime.parse(text, TIME_FORMATTER);
    }

    /**
     * 表头是否与模板一致：支持 7 列中文模板、8 列中文导出文件（含末尾「监测状态」列）
     * 以及旧版 7 列英文表头，大小写不敏感。
     */
    public static boolean isExpectedHeader(List<String> header) {
        return matchesHeader(header, HEADER)
                || matchesHeader(header, EXPORT_HEADER)
                || matchesHeader(header, LEGACY_HEADER);
    }

    /** 是否为带「监测状态」只读列的 8 列导出表头 */
    public static boolean isExportHeader(List<String> header) {
        return matchesHeader(header, EXPORT_HEADER);
    }

    private static boolean matchesHeader(List<String> actual, List<String> expected) {
        if (actual == null || actual.size() != expected.size()) {
            return false;
        }
        for (int i = 0; i < expected.size(); i++) {
            String cell = actual.get(i) == null ? "" : actual.get(i).trim();
            if (!expected.get(i).equalsIgnoreCase(cell)) {
                return false;
            }
        }
        return true;
    }

    /**
     * 计算单条监测记录的可读状态文案，供导出 CSV 的「监测状态」列使用。
     * 判定口径与 {@link WarningRule} 一致：等于阈值即算超限。
     */
    public static String evaluateStatusLabel(BigDecimal waterLevel, BigDecimal warningWaterLevel,
                                             BigDecimal rainfall, BigDecimal warningRainfall) {
        boolean waterOver = exceeds(waterLevel, warningWaterLevel);
        boolean rainOver = exceeds(rainfall, warningRainfall);
        if (waterOver && rainOver) {
            return "水位与雨量超限";
        }
        if (waterOver) {
            return "水位超警戒";
        }
        if (rainOver) {
            return "雨量超预警";
        }
        return "正常";
    }

    public static boolean isBlankRow(List<String> cells) {
        if (cells == null) {
            return true;
        }
        for (String cell : cells) {
            if (cell != null && !cell.isBlank()) {
                return false;
            }
        }
        return true;
    }

    /**
     * 单行校验。只做"纯规则"部分，不查库：
     * 水库是否存在由调用方传入 {@code knownReservoirNames} 判定，判重由调用方另行处理。
     *
     * @param cells               该行字段
     * @param knownReservoirNames 库中存在的水库名称集合
     * @param thresholds          水库名称 → (警戒水位, 预警雨量)，用于统计是否超阈值
     * @param now                 当前时间，便于测试注入
     * @return 校验结果
     */
    public static ImportRowResult validate(List<String> cells,
                                           java.util.Set<String> knownReservoirNames,
                                           Map<String, BigDecimal[]> thresholds,
                                           LocalDateTime now) {
        if (cells == null || cells.size() != HEADER.size()) {
            int actual = cells == null ? 0 : cells.size();
            return ImportRowResult.fail("列数与表头不符，应为 " + HEADER.size() + " 列，实际 " + actual + " 列");
        }
        ImportRowResult.MonitorDataLine line = ImportRowResult.MonitorDataLine.of(cells);
        if (line.reservoirName().isEmpty()) {
            return ImportRowResult.fail("水库名称为空");
        }
        if (!knownReservoirNames.contains(line.reservoirName())) {
            return ImportRowResult.fail("水库不存在：" + line.reservoirName());
        }
        if (line.monitorTimeText().isEmpty()) {
            return ImportRowResult.fail("监测时间为空，应为 yyyy-MM-dd HH:mm:ss");
        }
        LocalDateTime monitorTime;
        try {
            monitorTime = parseTime(line.monitorTimeText());
        } catch (DateTimeParseException ex) {
            return ImportRowResult.fail("时间格式错误：" + line.monitorTimeText() + "，应为 yyyy-MM-dd HH:mm:ss");
        }
        if (monitorTime.isAfter(now)) {
            return ImportRowResult.fail("监测时间晚于当前时间：" + line.monitorTimeText());
        }
        BigDecimal[] values = new BigDecimal[3];
        String[] labels = {"水位", "雨量", "库容"};
        String[] texts = {line.waterLevelText(), line.rainfallText(), line.storageCapacityText()};
        for (int i = 0; i < 3; i++) {
            String text = texts[i];
            if (text.isEmpty()) {
                continue;
            }
            try {
                values[i] = new BigDecimal(text);
            } catch (NumberFormatException ex) {
                return ImportRowResult.fail(labels[i] + "不是有效数值：" + text);
            }
            if (values[i].signum() < 0) {
                return ImportRowResult.fail(labels[i] + "不能为负数：" + text);
            }
        }
        if (values[0] == null && values[1] == null && values[2] == null) {
            return ImportRowResult.fail("监测值全为空，水位、雨量、库容至少填一项");
        }
        if (line.dataSource().length() > MAX_DATA_SOURCE_LENGTH) {
            return ImportRowResult.fail("数据来源超过 " + MAX_DATA_SOURCE_LENGTH + " 字：" + line.dataSource());
        }
        if (line.remark().length() > MAX_REMARK_LENGTH) {
            return ImportRowResult.fail("备注超过 " + MAX_REMARK_LENGTH + " 字");
        }
        BigDecimal[] threshold = thresholds == null ? null : thresholds.get(line.reservoirName());
        boolean overThreshold = false;
        if (threshold != null) {
            overThreshold = exceeds(values[0], threshold[0]) || exceeds(values[1], threshold[1]);
        }
        return ImportRowResult.ok(line, overThreshold);
    }

    /** 判定口径与 {@link WarningRule} 一致：等于阈值即算达到 */
    private static boolean exceeds(BigDecimal value, BigDecimal threshold) {
        return value != null && threshold != null && value.compareTo(threshold) >= 0;
    }
}
