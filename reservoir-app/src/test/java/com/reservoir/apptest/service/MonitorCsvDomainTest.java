package com.reservoir.apptest.service;

import com.reservoir.domain.monitor.model.valobj.ImportRowResult;
import com.reservoir.domain.monitor.service.CsvCodec;
import com.reservoir.domain.monitor.service.MonitorCsvTemplate;
import com.reservoir.types.exception.BusinessException;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * CSV 编解码与导入行校验的单元测试（不启 Spring、不连库）。
 */
class MonitorCsvDomainTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 11, 12, 0);
    private static final Set<String> KNOWN = Set.of("清泉水库", "石门水库");
    private static final Map<String, BigDecimal[]> THRESHOLDS = Map.of(
            "清泉水库", new BigDecimal[]{new BigDecimal("125.00"), new BigDecimal("50.00")});

    private ImportRowResult validate(String... cells) {
        return MonitorCsvTemplate.validate(List.of(cells), KNOWN, THRESHOLDS, NOW);
    }

    @Test
    void shouldStripBomAndParseQuotedFields() {
        List<List<String>> rows = CsvCodec.parse(
                "\uFEFFa,b,c\r\n1,\"含,逗号\",\"含\"\"引号\"\"\"\r\n");
        assertEquals(2, rows.size());
        assertEquals(List.of("a", "b", "c"), rows.get(0));
        assertEquals(List.of("1", "含,逗号", "含\"引号\""), rows.get(1));
    }

    @Test
    void shouldSupportAllThreeLineEndings() {
        assertEquals(3, CsvCodec.parse("a,b\r\nc,d\ne,f").size());
        assertEquals(3, CsvCodec.parse("a,b\rc,d\ne,f").size());
    }

    @Test
    void shouldEscapeWhenWriting() {
        String csv = CsvCodec.write(List.of("h1", "h2"), List.of(List.of("含,逗号", "含\"引号\"")));
        assertEquals("h1,h2\r\n\"含,逗号\",\"含\"\"引号\"\"\"\r\n", csv);
    }

    @Test
    void writeThenParseShouldRoundTrip() {
        List<String> row = List.of("清泉水库", "2026-05-01 08:00:00", "124.10", "", "800.00", "", "备注,含逗号");
        String csv = CsvCodec.write(MonitorCsvTemplate.HEADER, List.of(row));
        List<List<String>> parsed = CsvCodec.parse(csv);
        assertEquals(MonitorCsvTemplate.HEADER, parsed.get(0));
        assertEquals(row, parsed.get(1));
    }

    @Test
    void shouldRejectNonUtf8Bytes() {
        byte[] gbk = "清泉水库".getBytes(Charset.forName("GBK"));
        BusinessException ex = assertThrows(BusinessException.class, () -> CsvCodec.decodeUtf8(gbk));
        assertTrue(ex.getMessage().contains("UTF-8"));
    }

    @Test
    void shouldRejectHeaderWithWrongColumnOrder() {
        assertTrue(MonitorCsvTemplate.isExpectedHeader(MonitorCsvTemplate.HEADER));
        assertTrue(MonitorCsvTemplate.isExpectedHeader(MonitorCsvTemplate.EXPORT_HEADER));
        assertTrue(MonitorCsvTemplate.isExpectedHeader(MonitorCsvTemplate.LEGACY_HEADER));
        assertFalse(MonitorCsvTemplate.isExpectedHeader(List.of("监测时间", "水库名称")));
        assertFalse(MonitorCsvTemplate.isExpectedHeader(
                List.of("水库名称", "监测时间", "水位(m)", "雨量(mm)", "库容(万m³)", "数据来源")));
    }

    @Test
    void shouldEvaluateReadableExportStatus() {
        BigDecimal wLimit = new BigDecimal("125.00");
        BigDecimal rLimit = new BigDecimal("50.00");
        assertEquals("正常", MonitorCsvTemplate.evaluateStatusLabel(new BigDecimal("124.90"), wLimit, new BigDecimal("10.00"), rLimit));
        assertEquals("水位超警戒", MonitorCsvTemplate.evaluateStatusLabel(new BigDecimal("125.00"), wLimit, new BigDecimal("10.00"), rLimit));
        assertEquals("雨量超预警", MonitorCsvTemplate.evaluateStatusLabel(new BigDecimal("124.00"), wLimit, new BigDecimal("50.00"), rLimit));
        assertEquals("水位与雨量超限", MonitorCsvTemplate.evaluateStatusLabel(new BigDecimal("126.00"), wLimit, new BigDecimal("60.00"), rLimit));
    }

    @Test
    void shouldAcceptValidRowAndFlagOverThreshold() {
        ImportRowResult ok = validate("清泉水库", "2026-05-01 08:00:00", "124.10", "", "800.00", "", "");
        assertTrue(ok.success());
        assertFalse(ok.overThreshold());
        assertEquals("模板导入", MonitorCsvTemplate.DEFAULT_DATA_SOURCE);

        // 等于阈值即算达到，与 WarningRule 口径一致
        ImportRowResult over = validate("清泉水库", "2026-05-01 08:00:00", "125.00", "", "", "", "");
        assertTrue(over.success());
        assertTrue(over.overThreshold());
    }

    @Test
    void shouldRejectNonExistentCalendarDate() {
        // STRICT 解析下 2026-02-30 不能被宽松地折成 02-28
        ImportRowResult result = validate("清泉水库", "2026-02-30 08:00:00", "124.00", "", "", "", "");
        assertFalse(result.success());
        assertTrue(result.errorMessage().contains("时间格式错误"));
    }

    @Test
    void shouldRejectFutureTimeAndBlankValues() {
        assertTrue(validate("清泉水库", "2026-12-12 00:00:00", "124.00", "", "", "", "")
                .errorMessage().contains("晚于当前时间"));
        assertTrue(validate("清泉水库", "2026-05-01 08:00:00", "", "", "", "", "")
                .errorMessage().contains("监测值全为空"));
    }

    @Test
    void shouldRejectWrongColumnCountAndUnknownReservoir() {
        assertTrue(MonitorCsvTemplate.validate(List.of("清泉水库", "2026-05-01 08:00:00"),
                KNOWN, THRESHOLDS, NOW).errorMessage().contains("列数与表头不符"));
        assertTrue(validate("乌龙水库", "2026-05-01 08:00:00", "124.00", "", "", "", "")
                .errorMessage().contains("水库不存在"));
    }

    @Test
    void shouldRejectNegativeAndNonNumericValues() {
        assertTrue(validate("清泉水库", "2026-05-01 08:00:00", "-0.01", "", "", "", "")
                .errorMessage().contains("不能为负数"));
        assertTrue(validate("清泉水库", "2026-05-01 08:00:00", "abc", "", "", "", "")
                .errorMessage().contains("不是有效数值"));
    }

    @Test
    void shouldTreatUtf8BomPrefixedHeaderAsExpected() {
        byte[] bytes = ("\uFEFF" + String.join(",", MonitorCsvTemplate.HEADER) + "\r\n")
                .getBytes(StandardCharsets.UTF_8);
        List<List<String>> rows = CsvCodec.parse(CsvCodec.decodeUtf8(bytes));
        assertTrue(MonitorCsvTemplate.isExpectedHeader(rows.get(0)));
    }
}
