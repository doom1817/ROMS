package com.reservoir.application.service;

import com.reservoir.domain.ai.adapter.repository.IAiReportRepository;
import com.reservoir.domain.ai.model.entity.AiReportEntity;
import com.reservoir.domain.monitor.adapter.repository.IMonitorDataRepository;
import com.reservoir.domain.monitor.adapter.repository.IWarningRepository;
import com.reservoir.domain.monitor.model.entity.MonitorDataEntity;
import com.reservoir.domain.monitor.model.entity.WarningEntity;
import com.reservoir.domain.reservoir.adapter.repository.IReservoirRepository;
import com.reservoir.domain.reservoir.model.entity.ReservoirEntity;
import com.reservoir.types.common.PageResult;
import com.reservoir.types.enums.DictEnums;
import com.reservoir.types.exception.BusinessException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * AI 应用服务：生成运行报告与智能问答。
 * <p>降级策略：未配置 Key、超时或调用异常时回退到本地模板报告，主流程不受影响；
 * 降级日志只记录原因类别，不记录密钥、请求内容与堆栈。
 */
@Service
public class AiAppService {

    private static final Logger log = LoggerFactory.getLogger(AiAppService.class);

    private static final Set<String> REPORT_TYPES = Set.of(
            DictEnums.ReportType.DAILY.getCode(),
            DictEnums.ReportType.WEEKLY.getCode(),
            DictEnums.ReportType.MONTHLY.getCode());

    private static final String LOCAL_CHAT_FALLBACK =
            "当前未配置AI服务。建议先查看水位雨量、预警和巡检记录，再结合现场情况进行判断。";

    private final com.reservoir.application.config.AiProperties properties;
    private final IAiReportRepository reportRepository;
    private final IReservoirRepository reservoirRepository;
    private final IMonitorDataRepository monitorRepository;
    private final IWarningRepository warningRepository;
    private final RestClient restClient;

    public AiAppService(com.reservoir.application.config.AiProperties properties,
                        IAiReportRepository reportRepository,
                        IReservoirRepository reservoirRepository,
                        IMonitorDataRepository monitorRepository,
                        IWarningRepository warningRepository) {
        this.properties = properties;
        this.reportRepository = reportRepository;
        this.reservoirRepository = reservoirRepository;
        this.monitorRepository = monitorRepository;
        this.warningRepository = warningRepository;
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout((int) properties.getTimeout().toMillis());
        factory.setReadTimeout((int) properties.getTimeout().toMillis());
        String baseUrl = StringUtils.hasText(properties.getBaseUrl())
                ? properties.getBaseUrl() : "http://localhost";
        this.restClient = RestClient.builder()
                .baseUrl(baseUrl)
                .defaultHeader("Authorization", "Bearer " + properties.getApiKey())
                .requestFactory(factory)
                .build();
    }

    public AiReportEntity generate(Long reservoirId, String reportType, Long userId) {
        ReservoirEntity reservoir = requireReservoir(reservoirId);
        if (!REPORT_TYPES.contains(reportType)) {
            throw new BusinessException(400, "报告类型只允许：日报、周报、月报");
        }
        List<MonitorDataEntity> monitors = monitorRepository.findPage(reservoirId, null, null, 0, 10);
        List<WarningEntity> warnings = warningRepository.findPage(
                reservoirId, null, null, null, null, 0, 5);

        String prompt = "请根据以下水库运行数据生成一份简洁的" + reportType
                + "运行分析报告，包含运行概况、风险提示和管理建议："
                + "水库=" + reservoir.getReservoirName()
                + "，最近监测数据=" + describeMonitors(monitors)
                + "，最近预警=" + describeWarnings(warnings);
        String content = callModel(prompt);
        if (!StringUtils.hasText(content)) {
            content = localReport(monitors, warnings);
        }
        AiReportEntity report = new AiReportEntity();
        report.setReservoirId(reservoirId);
        report.setReportTitle(reservoir.getReservoirName() + reportType + "运行报告");
        report.setReportType(reportType);
        report.setReportContent(content);
        report.setGeneratedBy(userId);
        report.setCreateTime(LocalDateTime.now());
        return reportRepository.save(report);
    }

    public String answer(String question, Long reservoirId) {
        ReservoirEntity reservoir = requireReservoir(reservoirId);
        String prompt = "你是水库运行管理助手。请根据问题给出简洁、谨慎的回答。水库="
                + reservoir.getReservoirName() + "，问题=" + question;
        String content = callModel(prompt);
        return StringUtils.hasText(content) ? content : LOCAL_CHAT_FALLBACK;
    }

    public PageResult<AiReportEntity> page(Long reservoirId, long current, long size) {
        requireReservoir(reservoirId);
        int offset = (int) Math.max(0, (current - 1) * size);
        List<AiReportEntity> records = reportRepository.findPage(reservoirId, null, offset, (int) size);
        long total = reportRepository.countPage(reservoirId, null);
        return new PageResult<>(records, total, current, size);
    }

    private String localReport(List<MonitorDataEntity> monitors, List<WarningEntity> warnings) {
        return "运行概况：系统已采集最近 " + monitors.size() + " 条监测数据。\n"
                + "风险提示：当前共有 " + warnings.size() + " 条预警记录，请及时核查未处理预警。\n"
                + "管理建议：持续关注水位、雨量变化，按计划完成巡检并记录处置结果。";
    }

    private String describeMonitors(List<MonitorDataEntity> monitors) {
        return monitors.stream()
                .map(m -> "(" + m.getMonitorTime() + " 水位=" + m.getWaterLevel()
                        + " 雨量=" + m.getRainfall() + ")")
                .collect(Collectors.joining("; ", "[", "]"));
    }

    private String describeWarnings(List<WarningEntity> warnings) {
        return warnings.stream()
                .map(w -> "(" + w.getWarningType() + " " + w.getWarningLevel()
                        + " " + w.getProcessStatus() + ")")
                .collect(Collectors.joining("; ", "[", "]"));
    }

    @SuppressWarnings("unchecked")
    private String callModel(String prompt) {
        if (!properties.isEnabled() || !StringUtils.hasText(properties.getApiKey())) {
            return null;
        }
        try {
            Map<String, Object> body = Map.of("model", properties.getModel(), "messages", List.of(
                    Map.of("role", "user", "content", prompt)));
            Map<String, Object> result = restClient.post().uri("/chat/completions")
                    .body(body).retrieve().body(Map.class);
            List<Map<String, Object>> choices = (List<Map<String, Object>>) result.get("choices");
            if (choices == null || choices.isEmpty()) {
                return null;
            }
            Map<String, Object> message = (Map<String, Object>) choices.get(0).get("message");
            return message == null ? null : String.valueOf(message.get("content"));
        } catch (Exception e) {
            log.warn("AI 调用失败，已降级为本地报告，原因类别：{}", degradationCategory(e));
            return null;
        }
    }

    private String degradationCategory(Exception e) {
        return e instanceof ResourceAccessException ? "网络连接或超时" : "响应格式异常";
    }

    private ReservoirEntity requireReservoir(Long reservoirId) {
        return reservoirRepository.findById(reservoirId)
                .orElseThrow(() -> new BusinessException(404, "水库不存在"));
    }
}
