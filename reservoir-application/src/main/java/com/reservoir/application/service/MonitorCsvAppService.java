package com.reservoir.application.service;

import com.reservoir.api.dto.MonitorImportError;
import com.reservoir.api.dto.MonitorImportResponse;
import com.reservoir.domain.monitor.adapter.repository.IMonitorDataRepository;
import com.reservoir.domain.monitor.model.entity.MonitorDataEntity;
import com.reservoir.domain.monitor.model.valobj.ImportRowResult;
import com.reservoir.domain.monitor.service.CsvCodec;
import com.reservoir.domain.monitor.service.MonitorCsvTemplate;
import com.reservoir.domain.reservoir.adapter.repository.IReservoirRepository;
import com.reservoir.domain.reservoir.model.entity.ReservoirEntity;
import com.reservoir.types.annotations.OperationLog;
import com.reservoir.types.context.OperationLogContext;
import com.reservoir.types.exception.BusinessException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.text.Collator;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 监测数据 CSV 导入导出的应用编排。
 *
 * <p>入参是字节数组而不是 {@code MultipartFile}：应用层不依赖 Web 上传类型，
 * 与 {@link FileAppService#upload} 的处理方式保持一致，便于单测直接构造字节。</p>
 *
 * <p>导入不自动生成预警：一张 200 行的表里若有 60 条超标，一次性生成几十上百条预警会把预警列表淹没，
 * 值班人员反而看不到真正需要处理的那几条。折中做法是导入完成后告诉用户"有 M 条超过阈值"，
 * 由用户自行决定是否处理（编辑该条数据会触发自动重算）。这一点必须在论文里写明，
 * 否则会被质疑"为什么导进去不报警"。</p>
 *
 * <p>逐行校验、单行失败不影响其他行；正确行照常入库，错误行返回文件真实行号便于定位。</p>
 */
@Service
public class MonitorCsvAppService {

    private static final Logger log = LoggerFactory.getLogger(MonitorCsvAppService.class);

    /** 错误明细最多回传条数，避免一张错表把响应体撑爆 */
    private static final int MAX_REPORTED_ERRORS = 100;

    /** 导出单次上限，与趋势接口"超 1000 点返回 400"口径一致 */
    public static final int EXPORT_MAX_ROWS = 1000;

    /** UTF-8 BOM：Excel 打开无 BOM 的 UTF-8 CSV 会把中文显示成乱码 */
    public static final String UTF8_BOM = "\uFEFF";

    private final IMonitorDataRepository monitorRepository;
    private final IReservoirRepository reservoirRepository;

    public MonitorCsvAppService(IMonitorDataRepository monitorRepository,
                                IReservoirRepository reservoirRepository) {
        this.monitorRepository = monitorRepository;
        this.reservoirRepository = reservoirRepository;
    }

    /**
     * 导入 CSV。一次性读入全部行再逐行处理，2000 行的规模不带来内存压力；
     * 整批在一个事务内，中途出现非行级异常（如连接断开）时不会留下半截数据。
     */
    @Transactional
    @OperationLog(module = "监测", action = "导入", targetType = "MONITOR_DATA")
    public MonitorImportResponse importCsv(byte[] content, long fileSize, String fileName) {
        if (content == null || content.length == 0) {
            throw new BusinessException(400, "请选择要导入的 CSV 文件");
        }
        if (fileSize > MonitorCsvTemplate.MAX_FILE_SIZE) {
            throw new BusinessException(400, "CSV 文件不能超过 5MB，请拆分后分批导入");
        }
        List<List<String>> rows = CsvCodec.parse(CsvCodec.decodeUtf8(content));
        if (rows.isEmpty()) {
            throw new BusinessException(400, "CSV 文件为空，请下载模板后填写");
        }
        List<String> headerRow = rows.get(0);
        if (!MonitorCsvTemplate.isExpectedHeader(headerRow)) {
            throw new BusinessException(400, "表头与模板不一致，应为："
                    + String.join(",", MonitorCsvTemplate.HEADER) + "，请下载模板后填写");
        }
        boolean hasExportStatusCol = MonitorCsvTemplate.isExportHeader(headerRow);
        List<List<String>> dataRows = rows.subList(1, rows.size());
        if (dataRows.isEmpty()) {
            throw new BusinessException(400, "CSV 只有表头没有数据行，请填写后再导入");
        }
        if (dataRows.size() > MonitorCsvTemplate.MAX_ROWS) {
            throw new BusinessException(400, "单次最多导入 " + MonitorCsvTemplate.MAX_ROWS
                    + " 行，当前 " + dataRows.size() + " 行，请分批导入");
        }

        Map<String, ReservoirEntity> reservoirByName = new HashMap<>();
        for (ReservoirEntity reservoir : reservoirRepository.findAll()) {
            reservoirByName.put(reservoir.getReservoirName(), reservoir);
        }
        Set<String> knownNames = new HashSet<>(reservoirByName.keySet());
        Map<String, BigDecimal[]> thresholds = new HashMap<>();
        for (Map.Entry<String, ReservoirEntity> entry : reservoirByName.entrySet()) {
            thresholds.put(entry.getKey(), new BigDecimal[]{
                    entry.getValue().getWarningWaterLevel(), entry.getValue().getWarningRainfall()});
        }

        LocalDateTime now = LocalDateTime.now();
        List<MonitorImportError> errors = new ArrayList<>();
        int successCount = 0;
        int failCount = 0;
        int blankRowCount = 0;
        int overThresholdCount = 0;
        // 文件内自身重复也要拦：同一时刻写两次在库里就是两条冲突记录
        Set<String> seen = new HashSet<>();

        for (int index = 0; index < dataRows.size(); index++) {
            // 表头为第 1 行，数据从第 2 行起，行号与用户在 Excel 里看到的一致
            int lineNumber = index + 2;
            List<String> cells = dataRows.get(index);
            if (MonitorCsvTemplate.isBlankRow(cells)) {
                blankRowCount++;
                continue;
            }
            // 若导入的是 8 列导出文件，自动剥离末尾只读「监测状态」列后复用 7 列校验规则
            List<String> normalizedCells = (hasExportStatusCol && cells.size() == MonitorCsvTemplate.EXPORT_HEADER.size())
                    ? cells.subList(0, MonitorCsvTemplate.HEADER.size())
                    : cells;
            ImportRowResult result = MonitorCsvTemplate.validate(normalizedCells, knownNames, thresholds, now);
            String message = result.errorMessage();
            if (result.success()) {
                ReservoirEntity reservoir = reservoirByName.get(result.monitorData().reservoirName());
                LocalDateTime monitorTime = MonitorCsvTemplate.parseTime(result.monitorData().monitorTimeText());                String dedupKey = reservoir.getId() + "|" + monitorTime;
                if (!seen.add(dedupKey) || monitorRepository.existsByReservoirAndTime(reservoir.getId(), monitorTime)) {
                    message = "与已有记录重复：该水库在该时刻的监测数据已存在";
                } else {
                    monitorRepository.save(toEntity(result.monitorData(), reservoir.getId(), monitorTime));
                    successCount++;
                    if (result.overThreshold()) {
                        overThresholdCount++;
                    }
                    continue;
                }
            }
            failCount++;
            if (errors.size() < MAX_REPORTED_ERRORS) {
                errors.add(new MonitorImportError(lineNumber, message));
            }
        }

        OperationLogContext.append("导入 " + nullToEmpty(fileName) + " 共 " + dataRows.size()
                + " 行：成功 " + successCount + " 行，失败 " + failCount
                + " 行，超阈值 " + overThresholdCount + " 行");
        log.info("监测数据导入完成：文件={}，成功 {} 行，失败 {} 行，超阈值 {} 行，跳过空行 {} 行",
                fileName, successCount, failCount, overThresholdCount, blankRowCount);
        return new MonitorImportResponse(successCount, failCount, errors, overThresholdCount);
    }

    /**
     * 导出当前筛选结果为 CSV 文本（含 UTF-8 BOM）。
     *
     * <p>导出的是"当前筛选结果"而非全表：全表导出既限制不了体积，也让导出变成绕过分页看全量的后门。</p>
     */
    @OperationLog(module = "监测", action = "导出", targetType = "MONITOR_DATA")
    public String exportCsv(Long reservoirId, LocalDateTime startTime, LocalDateTime endTime) {
        if (startTime != null && endTime != null && startTime.isAfter(endTime)) {
            throw new BusinessException(400, "开始时间不能晚于结束时间");
        }
        Map<Long, ReservoirEntity> reservoirById = new HashMap<>();
        for (ReservoirEntity reservoir : reservoirRepository.findAll()) {
            reservoirById.put(reservoir.getId(), reservoir);
        }
        // 多取 1 行用于判断超限，省掉一次 count 查询
        List<MonitorDataEntity> rawRecords = monitorRepository.findForExport(
                reservoirId, startTime, endTime, EXPORT_MAX_ROWS + 1);
        if (rawRecords.size() > EXPORT_MAX_ROWS) {
            throw new BusinessException(400, "本次筛选结果超过 " + EXPORT_MAX_ROWS
                    + " 行，请缩小时间范围或指定水库后再导出");
        }
        if (rawRecords.isEmpty()) {
            throw new BusinessException(400, "当前筛选结果没有数据可导出");
        }

        // 按水库归类排序（同一水库数据集中排列，库内按监测时间倒序），便于人工在 Excel 中查阅
        Collator zhCollator = Collator.getInstance(Locale.CHINA);
        List<MonitorDataEntity> records = new ArrayList<>(rawRecords);
        records.sort(Comparator
                .comparing((MonitorDataEntity r) -> reservoirNameOf(reservoirById, r.getReservoirId()), zhCollator)
                .thenComparing(MonitorDataEntity::getMonitorTime, Comparator.nullsLast(Comparator.reverseOrder()))
                .thenComparing(MonitorDataEntity::getId, Comparator.nullsLast(Comparator.reverseOrder())));

        List<List<String>> rows = new ArrayList<>(records.size());
        for (MonitorDataEntity record : records) {
            ReservoirEntity reservoir = reservoirById.get(record.getReservoirId());
            String statusLabel = MonitorCsvTemplate.evaluateStatusLabel(
                    record.getWaterLevel(),
                    reservoir == null ? null : reservoir.getWarningWaterLevel(),
                    record.getRainfall(),
                    reservoir == null ? null : reservoir.getWarningRainfall());
            // 字段白名单：逐列手写，绝不整实体序列化，避免日后实体新增敏感字段被顺带导出
            rows.add(List.of(
                    reservoir == null ? "" : nullToEmpty(reservoir.getReservoirName()),
                    MonitorCsvTemplate.formatTime(record.getMonitorTime()),
                    plain(record.getWaterLevel()),
                    plain(record.getRainfall()),
                    plain(record.getStorageCapacity()),
                    nullToEmpty(record.getDataSource()),
                    nullToEmpty(record.getRemark()),
                    statusLabel));
        }
        OperationLogContext.append("导出监测数据 " + records.size() + " 行，筛选条件：水库 "
                + (reservoirId == null ? "全部"
                : reservoirNameOf(reservoirById, reservoirId))
                + "，时间 " + (startTime == null ? "不限" : startTime)
                + " ~ " + (endTime == null ? "不限" : endTime));
        return UTF8_BOM + CsvCodec.write(MonitorCsvTemplate.EXPORT_HEADER, rows);
    }

    private String reservoirNameOf(Map<Long, ReservoirEntity> reservoirById, Long id) {
        if (id == null) {
            return "";
        }
        ReservoirEntity reservoir = reservoirById.get(id);
        return reservoir == null ? String.valueOf(id) : nullToEmpty(reservoir.getReservoirName());
    }

    /** 导入模板：只有表头，不含示例数据，避免用户误把示例行当真实数据导入 */
    public String buildTemplate() {
        return UTF8_BOM + CsvCodec.write(MonitorCsvTemplate.HEADER, List.of());
    }

    private MonitorDataEntity toEntity(ImportRowResult.MonitorDataLine line, Long reservoirId,
                                       LocalDateTime monitorTime) {
        BigDecimal waterLevel = line.waterLevelText().isEmpty() ? null : new BigDecimal(line.waterLevelText());
        BigDecimal rainfall = line.rainfallText().isEmpty() ? null : new BigDecimal(line.rainfallText());
        BigDecimal storageCapacity = line.storageCapacityText().isEmpty()
                ? null : new BigDecimal(line.storageCapacityText());
        String dataSource = line.dataSource().isEmpty()
                ? MonitorCsvTemplate.DEFAULT_DATA_SOURCE : line.dataSource();
        return new MonitorDataEntity(reservoirId, monitorTime, waterLevel, rainfall, storageCapacity,
                dataSource, line.remark().isEmpty() ? null : line.remark());
    }

    private String plain(BigDecimal value) {
        return value == null ? "" : value.toPlainString();
    }

    private String nullToEmpty(String value) {
        return value == null ? "" : value;
    }
}
