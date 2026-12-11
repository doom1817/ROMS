package com.reservoir.api.dto;

import java.util.List;

/**
 * 监测数据 CSV 导入结果。
 *
 * @param successCount       成功入库行数
 * @param failCount          失败行数（真实失败数，不受 errors 明细条数上限影响）
 * @param errors             行级错误明细，最多回传前 100 条
 * @param overThresholdCount 成功入库的行中，达到任一警戒阈值的行数，供前端二次确认是否生成预警
 * @author kdoom
 */
public record MonitorImportResponse(
        int successCount,
        int failCount,
        List<MonitorImportError> errors,
        int overThresholdCount) {
}
