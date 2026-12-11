package com.reservoir.api.dto;

/**
 * CSV 导入的单行错误。
 *
 * @param row     文件中的实际行号（表头为第 1 行，数据从第 2 行起），与用户在 Excel 里看到的行号一致
 * @param message 失败原因
 * @author kdoom
 */
public record MonitorImportError(int row, String message) {
}
