package com.reservoir.domain.monitor.service;

import com.reservoir.types.exception.BusinessException;

import java.util.ArrayList;
import java.util.List;

/**
 * CSV 编解码器。纯逻辑，不依赖 Spring 与任何 IO 组件，便于独立单元测试。
 *
 * <p>只支持 RFC 4180 的常用子集，够用且可预期：
 * <ul>
 *   <li>字段可用双引号整体包裹，包裹内可含逗号与换行；</li>
 *   <li>包裹内两个连续双引号表示一个字面双引号；</li>
 *   <li>行分隔符兼容 {@code \r\n}、{@code \n} 与裸 {@code \r}（Excel 导出三种都可能出现）；</li>
 *   <li>首个 BOM 会被剥掉——Excel「另存为 CSV UTF-8」必然带 BOM，不剥则表头首列匹配不上。</li>
 * </ul>
 *
 * <p>不引入 POI / Commons CSV：第一期只需要"把台账导进来"，为它引一个解析库不划算。
 */
public final class CsvCodec {

    private static final char BOM = '\uFEFF';

    private CsvCodec() {
    }

    /**
     * 解析为行 × 列的二维表。空行保留（内容为空列表），以便按文件原始行号报错。
     *
     * @param text CSV 全文
     * @return 行列表，每行是字段列表
     */
    public static List<List<String>> parse(String text) {
        List<List<String>> rows = new ArrayList<>();
        if (text == null || text.isEmpty()) {
            return rows;
        }
        if (text.charAt(0) == BOM) {
            text = text.substring(1);
        }
        List<String> current = new ArrayList<>();
        StringBuilder field = new StringBuilder();
        boolean quoted = false;
        int length = text.length();
        for (int i = 0; i < length; i++) {
            char ch = text.charAt(i);
            if (quoted) {
                if (ch == '"') {
                    if (i + 1 < length && text.charAt(i + 1) == '"') {
                        field.append('"');
                        i++;
                    } else {
                        quoted = false;
                    }
                } else {
                    field.append(ch);
                }
                continue;
            }
            switch (ch) {
                case '"' -> quoted = true;
                case ',' -> {
                    current.add(field.toString());
                    field.setLength(0);
                }
                case '\r' -> {
                    // 裸 \r 也当换行；\r\n 由下一个 \n 分支处理，这里直接换行不影响结果
                    current.add(field.toString());
                    field.setLength(0);
                    rows.add(current);
                    current = new ArrayList<>();
                    if (i + 1 < length && text.charAt(i + 1) == '\n') {
                        i++;
                    }
                }
                case '\n' -> {
                    current.add(field.toString());
                    field.setLength(0);
                    rows.add(current);
                    current = new ArrayList<>();
                }
                default -> field.append(ch);
            }
        }
        // 文件末尾没有换行时，最后一个字段仍待收尾
        if (field.length() > 0 || !current.isEmpty()) {
            current.add(field.toString());
            rows.add(current);
        }
        return rows;
    }

    /**
     * 生成 CSV 文本，行分隔符固定 {@code \r\n}（Excel 在 Windows 上最稳），
     * 含逗号、双引号或换行的字段自动加引号转义。
     *
     * @param header 表头
     * @param rows   数据行，元素数量应与表头一致
     * @return 不含 BOM 的 CSV 文本，BOM 由调用方按导出场景决定是否添加
     */
    public static String write(List<String> header, List<List<String>> rows) {
        StringBuilder sb = new StringBuilder();
        appendLine(sb, header);
        if (rows != null) {
            for (List<String> row : rows) {
                appendLine(sb, row);
            }
        }
        return sb.toString();
    }

    private static void appendLine(StringBuilder sb, List<String> cells) {
        if (cells == null) {
            sb.append("\r\n");
            return;
        }
        for (int i = 0; i < cells.size(); i++) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append(escape(cells.get(i)));
        }
        sb.append("\r\n");
    }

    private static String escape(String value) {
        if (value == null || value.isEmpty()) {
            return "";
        }
        boolean needQuote = value.indexOf(',') >= 0 || value.indexOf('"') >= 0
                || value.indexOf('\n') >= 0 || value.indexOf('\r') >= 0;
        return needQuote ? '"' + value.replace("\"", "\"\"") + '"' : value;
    }

    /**
     * 严格按 UTF-8 解码字节。GBK 编码的文件会在此抛异常，
     * 从而给出"请另存为 UTF-8"的明确提示，而不是让中文水库名变成乱码后再报"水库不存在"。
     *
     * @param bytes 文件字节
     * @return 文本
     */
    public static String decodeUtf8(byte[] bytes) {
        try {
            return java.nio.charset.StandardCharsets.UTF_8.newDecoder()
                    .decode(java.nio.ByteBuffer.wrap(bytes))
                    .toString();
        } catch (java.nio.charset.CharacterCodingException ex) {
            throw new BusinessException(400, "文件不是 UTF-8 编码，请用 Excel 另存为「CSV UTF-8」后重试");
        }
    }
}
