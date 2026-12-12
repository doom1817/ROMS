package com.reservoir.application.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.reservoir.api.dto.AiAnswerResponse;
import com.reservoir.domain.ai.adapter.repository.IAiReportRepository;
import com.reservoir.domain.ai.model.entity.AiReportEntity;
import com.reservoir.domain.ai.model.valobj.AiFunctions;
import com.reservoir.domain.ai.adapter.gateway.ChatCompletionGateway;
import com.reservoir.domain.ai.service.AnswerGrounding;
import com.reservoir.domain.equipment.adapter.repository.IEquipmentRepository;
import com.reservoir.domain.inspection.adapter.repository.IHazardRepository;
import com.reservoir.domain.inspection.adapter.repository.IInspectionRepository;
import com.reservoir.domain.monitor.adapter.repository.IMonitorDataRepository;
import com.reservoir.domain.monitor.adapter.repository.IWarningRepository;
import com.reservoir.domain.monitor.model.entity.MonitorDataEntity;
import com.reservoir.domain.monitor.model.entity.WarningEntity;
import com.reservoir.domain.monitor.model.valobj.TrendHintVO;
import com.reservoir.domain.reservoir.adapter.repository.IReservoirRepository;
import com.reservoir.domain.reservoir.model.entity.ReservoirEntity;
import com.reservoir.types.annotations.OperationLog;
import com.reservoir.types.common.PageResult;
import com.reservoir.types.context.LoginUser;
import com.reservoir.types.context.OperationLogContext;
import com.reservoir.types.enums.DictEnums;
import com.reservoir.types.exception.BusinessException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashSet;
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

    /** 模型给出了事实池里没有的数值时使用，明确说明"没查到"而不是编一个 */
    private static final String GROUNDING_FALLBACK =
            "这个问题需要核对具体数据，但模型给出的数值未能在系统数据中找到出处。"
                    + "请到监测数据、预警或隐患页面查看原始记录，或换个问法再试。";

    /** 一次问答最多的"模型要函数 → 执行 → 回灌"轮次 */
    private static final int MAX_TOOL_ROUNDS = 4;

    private final com.reservoir.application.config.AiProperties properties;
    private final IAiReportRepository reportRepository;
    private final IReservoirRepository reservoirRepository;
    private final IMonitorDataRepository monitorRepository;
    private final IWarningRepository warningRepository;
    private final AiFunctionExecutor executor;
    private final ChatCompletionGateway gateway;
    private final IHazardRepository hazardRepository;
    private final IInspectionRepository inspectionRepository;
    private final IEquipmentRepository equipmentRepository;
    private final TrendAppService trendAppService;
    private final ObjectMapper objectMapper = new ObjectMapper()
            .registerModule(new JavaTimeModule())
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);

    /** 保留七参构造，兼容既有单元测试 */
    public AiAppService(com.reservoir.application.config.AiProperties properties,
                        IAiReportRepository reportRepository,
                        IReservoirRepository reservoirRepository,
                        IMonitorDataRepository monitorRepository,
                        IWarningRepository warningRepository,
                        AiFunctionExecutor executor,
                        ChatCompletionGateway gateway) {
        this(properties, reportRepository, reservoirRepository, monitorRepository, warningRepository,
                executor, gateway, null, null, null, null);
    }

    @Autowired
    public AiAppService(com.reservoir.application.config.AiProperties properties,
                        IAiReportRepository reportRepository,
                        IReservoirRepository reservoirRepository,
                        IMonitorDataRepository monitorRepository,
                        IWarningRepository warningRepository,
                        AiFunctionExecutor executor,
                        ChatCompletionGateway gateway,
                        IHazardRepository hazardRepository,
                        IInspectionRepository inspectionRepository,
                        IEquipmentRepository equipmentRepository,
                        TrendAppService trendAppService) {
        this.properties = properties;
        this.reportRepository = reportRepository;
        this.reservoirRepository = reservoirRepository;
        this.monitorRepository = monitorRepository;
        this.warningRepository = warningRepository;
        this.executor = executor;
        this.gateway = gateway;
        this.hazardRepository = hazardRepository;
        this.inspectionRepository = inspectionRepository;
        this.equipmentRepository = equipmentRepository;
        this.trendAppService = trendAppService;
    }

    public AiReportEntity generate(Long reservoirId, String reportType, Long userId) {
        ReservoirEntity reservoir = requireReservoir(reservoirId);
        if (!REPORT_TYPES.contains(reportType)) {
            throw new BusinessException(400, "报告类型只允许：日报、周报、月报");
        }
        ReportSnapshot snapshot = buildReportSnapshot(reservoir, reportType);

        String prompt = "请根据以下水库真实周期运行快照，生成一份严谨、简洁的" + reportType
                + "运行分析报告（分“运行概况”“风险提示”“管理建议”三节，只能引用提供的数据，不要编造数值）：\n"
                + snapshot.toPromptText();
        String content = callModel(prompt);
        if (!StringUtils.hasText(content)) {
            content = localReport(snapshot);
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

    /**
     * 智能问答（P6 function calling）。
     *
     * <p>流程是一条有边界的循环：把问题连同函数清单交给模型 → 模型要求调用函数 →
     * 本服务执行并把结果回灌 → 模型给出答案。最多 {@link #MAX_TOOL_ROUNDS} 轮，
     * 防止模型反复调用同一函数把一轮问答拖成几十次查询。</p>
     *
     * <p>硬红线：答案里的数值必须能在函数返回的事实池里找到出处，
     * 否则整段换成兜底回答（{@link AnswerGrounding}）。这条规则比"答得漂亮"重要——
     * 老师问到某个水位时，一个编出来的数字比"未查到"伤害大得多。</p>
     */
    public AiAnswerResponse answer(String question, Long reservoirId, LoginUser viewer) {
        requireReservoir(reservoirId);
        if (!properties.isEnabled() || !StringUtils.hasText(properties.getApiKey())) {
            return new AiAnswerResponse(LOCAL_CHAT_FALLBACK, List.of(), "未配置AI服务");
        }
        return askWithFunctions(question, reservoirId, viewer);
    }

    /**
     * 带操作日志的问答入口：记原问句、调用的函数与降级原因。
     * 问句不超 200 字，日志里完整保留，便于事后核对"AI 当时看到了什么数据"。
     */
    @OperationLog(module = "AI", action = "问答", targetType = "AI_QUERY", targetIdParam = "reservoirId")
    public AiAnswerResponse chat(String question, Long reservoirId, LoginUser viewer) {
        AiAnswerResponse response = answer(question, reservoirId, viewer);
        OperationLogContext.append("问题：" + question
                + "；调用数据函数：" + (response.calledFunctions().isEmpty()
                ? "无" : String.join("、", response.calledFunctions()))
                + (response.degradedReason() == null ? "" : "；降级原因：" + response.degradedReason()));
        return response;
    }

    private AiAnswerResponse askWithFunctions(String question, Long reservoirId, LoginUser viewer) {
        ReservoirEntity reservoir = requireReservoir(reservoirId);
        List<Map<String, Object>> messages = new ArrayList<>();
        messages.add(Map.of("role", "system", "content", systemPrompt(reservoir)));
        messages.add(Map.of("role", "user", "content", question));

        // 事实池：所有函数返回值累积，作为答案数值的唯一出处
        Set<BigDecimal> factPool = new LinkedHashSet<>();
        // 用户问句里自己提到的数字也算合法出处：模型复述"您请求了 50 条"不是编造
        factPool.addAll(AnswerGrounding.collectFacts(question));
        List<String> calledFunctions = new ArrayList<>();
        // 只读函数天然安全，但仍按角色裁剪：INSPECTOR 只看本人范围的隐患
        Map<String, Object> tools = buildTools();

        for (int round = 0; round < MAX_TOOL_ROUNDS; round++) {
            Map<String, Object> message = callModelWithTools(messages, tools);
            if (message == null) {
                return new AiAnswerResponse(LOCAL_CHAT_FALLBACK, calledFunctions, "模型调用失败");
            }
            List<Map<String, Object>> toolCalls = asList(message.get("tool_calls"));
            if (toolCalls.isEmpty()) {
                String content = message.get("content") == null ? "" : String.valueOf(message.get("content"));
                if (!StringUtils.hasText(content)) {
                    return new AiAnswerResponse(LOCAL_CHAT_FALLBACK, calledFunctions, "模型未返回内容");
                }
                List<String> unsupported = AnswerGrounding.findUnsupportedNumbers(
                        content, factPool, !calledFunctions.isEmpty());
                if (!unsupported.isEmpty()) {
                    log.warn("问答答案存在无出处数值，已替换为兜底回答，数量：{}", unsupported.size());
                    return new AiAnswerResponse(
                            GROUNDING_FALLBACK + "（未能核对：" + String.join("、", unsupported) + "）",
                            calledFunctions, "答案数值无数据支撑");
                }
                return new AiAnswerResponse(content, calledFunctions, null);
            }

            // 先把模型的 assistant 消息（含 tool_calls）压回上下文，否则后续工具消息无处归属
            messages.add(message);
            for (Map<String, Object> toolCall : toolCalls) {
                String name = toolName(toolCall);
                String callId = String.valueOf(toolCall.get("id"));
                Object result;
                try {
                    result = executor.execute(name, reservoirId, viewer, toolArgs(toolCall));
                    calledFunctions.add(name);
                    factPool.addAll(AnswerGrounding.collectFacts(result));
                } catch (BusinessException e) {
                    // 单个函数失败不中断整轮问答，把失败原因回给模型让它换一种问法
                    result = Map.of("错误", e.getMessage());
                }
                messages.add(Map.of("role", "tool", "tool_call_id", callId,
                        "content", toJson(result)));
            }
        }
        log.warn("问答函数调用轮次超限，已降级为本地提示");
        return new AiAnswerResponse(LOCAL_CHAT_FALLBACK, calledFunctions, "函数调用轮次超限");
    }

    public PageResult<AiReportEntity> page(Long reservoirId, long current, long size) {
        requireReservoir(reservoirId);
        int offset = (int) Math.max(0, (current - 1) * size);
        List<AiReportEntity> records = reportRepository.findPage(reservoirId, null, offset, (int) size);
        long total = reportRepository.countPage(reservoirId, null);
        return new PageResult<>(records, total, current, size);
    }

    private ReportSnapshot buildReportSnapshot(ReservoirEntity reservoir, String reportType) {
        LocalDateTime windowEnd = LocalDateTime.now();
        int lookbackDays = switch (reportType) {
            case "日报" -> 1;
            case "周报" -> 7;
            default -> 30;
        };
        LocalDateTime windowStart = windowEnd.minusDays(lookbackDays);
        Long reservoirId = reservoir.getId();

        List<MonitorDataEntity> monitors = monitorRepository.findPage(reservoirId, windowStart, windowEnd, 0, 200);
        BigDecimal maxWl = null;
        BigDecimal minWl = null;
        BigDecimal sumWl = BigDecimal.ZERO;
        int wlCount = 0;
        BigDecimal totalRainfall = BigDecimal.ZERO;
        int rainCount = 0;
        for (MonitorDataEntity m : monitors) {
            if (m.getWaterLevel() != null) {
                BigDecimal wl = m.getWaterLevel();
                maxWl = maxWl == null || wl.compareTo(maxWl) > 0 ? wl : maxWl;
                minWl = minWl == null || wl.compareTo(minWl) < 0 ? wl : minWl;
                sumWl = sumWl.add(wl);
                wlCount++;
            }
            if (m.getRainfall() != null) {
                totalRainfall = totalRainfall.add(m.getRainfall());
                rainCount++;
            }
        }
        BigDecimal avgWl = wlCount == 0 ? null
                : sumWl.divide(BigDecimal.valueOf(wlCount), 2, RoundingMode.HALF_UP);

        List<WarningEntity> periodWarnings = warningRepository.findPage(
                reservoirId, null, null, windowStart, windowEnd, 0, 50);
        long periodWarningCount = warningRepository.countPage(reservoirId, null, null, windowStart, windowEnd);
        if (periodWarningCount == 0 && !periodWarnings.isEmpty()) {
            periodWarningCount = periodWarnings.size();
        }
        long unprocessedWarningCount = warningRepository.countPage(
                reservoirId, DictEnums.WarningProcessStatus.UNPROCESSED.getCode(), null, null, null);
        long transferredWarningCount = periodWarnings.stream()
                .filter(w -> DictEnums.WarningProcessDecision.TRANSFER.getCode().equals(w.getProcessDecision()))
                .count();

        long openHazardCount = hazardRepository == null ? 0L
                : hazardRepository.countOpen(reservoirId, null, false);
        long overdueHazardCount = hazardRepository == null ? 0L
                : hazardRepository.countPage(reservoirId, null, null, null, false, null, true);
        long closedHazardCount = hazardRepository == null ? 0L
                : hazardRepository.countPage(reservoirId, null,
                DictEnums.HazardProcessStatus.PROCESSED.getCode(), null, false, null, false);

        long periodInspectionCount = inspectionRepository == null ? 0L
                : inspectionRepository.countPage(reservoirId, null, null, windowStart, windowEnd);
        long abnormalInspectionCount = inspectionRepository == null ? 0L
                : inspectionRepository.countPage(reservoirId, null,
                DictEnums.InspectionStatus.ABNORMAL.getCode(), windowStart, windowEnd);

        long equipmentTotal = equipmentRepository == null ? 0L
                : equipmentRepository.countPage(reservoirId, null, null);
        long faultEquipmentCount = equipmentRepository == null ? 0L
                : equipmentRepository.countPage(reservoirId, null, DictEnums.EquipmentStatus.FAULT.getCode());
        long maintainingEquipmentCount = equipmentRepository == null ? 0L
                : equipmentRepository.countPage(reservoirId, null, DictEnums.EquipmentStatus.MAINTAINING.getCode());

        String trendSummary = "暂未评估";
        if (trendAppService != null) {
            try {
                TrendHintVO hint = trendAppService.estimate(reservoirId, null, null);
                if (hint != null) {
                    if (hint.estimable()) {
                        trendSummary = "呈上涨趋势（+" + hint.slope() + " m/h），预计 6 小时外推水位 "
                                + hint.forecastWaterLevel() + " m（风险分级：" + hint.riskLevel() + "）";
                    } else {
                        trendSummary = hint.reasonText() == null ? "当前无明显上涨风险" : hint.reasonText();
                    }
                }
            } catch (Exception ignored) {
                trendSummary = "暂不可估计";
            }
        }

        return new ReportSnapshot(
                reservoir.getReservoirName(), reportType, lookbackDays, windowStart, windowEnd,
                reservoir.getWarningWaterLevel(), reservoir.getGuaranteeWaterLevel(),
                monitors.size(), maxWl, minWl, avgWl, rainCount == 0 ? null : totalRainfall,
                periodWarningCount, unprocessedWarningCount, transferredWarningCount,
                openHazardCount, overdueHazardCount, closedHazardCount,
                periodInspectionCount, abnormalInspectionCount,
                equipmentTotal, faultEquipmentCount, maintainingEquipmentCount,
                trendSummary, periodWarnings);
    }

    private String localReport(ReportSnapshot s) {
        DateTimeFormatter fmt = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
        StringBuilder sb = new StringBuilder();
        sb.append("运行概况：").append(s.reservoirName()).append("近 ").append(s.lookbackDays()).append(" 天（")
                .append(fmt.format(s.windowStart())).append(" ~ ").append(fmt.format(s.windowEnd()))
                .append("）共采集监测数据 ").append(s.monitorCount()).append(" 条");
        if (s.maxWaterLevel() != null) {
            sb.append("，最高水位 ").append(s.maxWaterLevel()).append(" m，最低 ")
                    .append(s.minWaterLevel()).append(" m，平均 ").append(s.avgWaterLevel()).append(" m");
        }
        if (s.totalRainfall() != null) {
            sb.append("，累计雨量 ").append(s.totalRainfall()).append(" mm");
        }
        sb.append("；期内巡检 ").append(s.periodInspectionCount()).append(" 次（异常 ")
                .append(s.abnormalInspectionCount()).append(" 次）；在账设备 ").append(s.equipmentTotal())
                .append(" 台（故障 ").append(s.faultEquipmentCount()).append(" 台，维修中 ")
                .append(s.maintainingEquipmentCount()).append(" 台）。\n");

        sb.append("风险提示：期内新增预警 ").append(s.periodWarningCount()).append(" 条（其中转隐患 ")
                .append(s.transferredWarningCount()).append(" 条），当前未处理预警 ")
                .append(s.unprocessedWarningCount()).append(" 条；当前未闭环隐患 ")
                .append(s.openHazardCount()).append(" 条（逾期 ").append(s.overdueHazardCount())
                .append(" 条，累计已闭环 ").append(s.closedHazardCount()).append(" 条）；水位趋势：")
                .append(s.trendSummary()).append("。\n");

        sb.append("管理建议：");
        if (s.unprocessedWarningCount() > 0 || s.overdueHazardCount() > 0) {
            sb.append("优先核查未处理预警并督办逾期隐患，确保风险闭环；");
        }
        if (s.faultEquipmentCount() > 0) {
            sb.append("尽快安排故障设备检修并登记维修记录；");
        }
        sb.append("持续跟踪水位与雨量变化，按计划落实日常巡检（本报告由系统本地统计生成，仅供参考）。");
        return sb.toString();
    }

    private record ReportSnapshot(
            String reservoirName,
            String reportType,
            int lookbackDays,
            LocalDateTime windowStart,
            LocalDateTime windowEnd,
            BigDecimal warningWaterLevel,
            BigDecimal guaranteeWaterLevel,
            int monitorCount,
            BigDecimal maxWaterLevel,
            BigDecimal minWaterLevel,
            BigDecimal avgWaterLevel,
            BigDecimal totalRainfall,
            long periodWarningCount,
            long unprocessedWarningCount,
            long transferredWarningCount,
            long openHazardCount,
            long overdueHazardCount,
            long closedHazardCount,
            long periodInspectionCount,
            long abnormalInspectionCount,
            long equipmentTotal,
            long faultEquipmentCount,
            long maintainingEquipmentCount,
            String trendSummary,
            List<WarningEntity> recentWarnings) {

        String toPromptText() {
            DateTimeFormatter fmt = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
            StringBuilder sb = new StringBuilder();
            sb.append("水库：").append(reservoirName)
                    .append("，报告周期：").append(reportType).append("（近").append(lookbackDays).append("天，")
                    .append(fmt.format(windowStart)).append(" ~ ").append(fmt.format(windowEnd)).append("）\n");
            sb.append("阈值配置：警戒水位=").append(warningWaterLevel == null ? "未配置" : warningWaterLevel + "m")
                    .append("，保证水位=").append(guaranteeWaterLevel == null ? "未配置" : guaranteeWaterLevel + "m").append("\n");
            sb.append("监测聚合：样本数=").append(monitorCount)
                    .append("，最高水位=").append(maxWaterLevel == null ? "无" : maxWaterLevel + "m")
                    .append("，最低水位=").append(minWaterLevel == null ? "无" : minWaterLevel + "m")
                    .append("，平均水位=").append(avgWaterLevel == null ? "无" : avgWaterLevel + "m")
                    .append("，累计雨量=").append(totalRainfall == null ? "无" : totalRainfall + "mm").append("\n");
            sb.append("水位趋势：").append(trendSummary).append("\n");
            sb.append("预警情况：期内新增=").append(periodWarningCount)
                    .append("，转隐患=").append(transferredWarningCount)
                    .append("，当前未处理=").append(unprocessedWarningCount).append("\n");
            sb.append("隐患情况：当前未闭环=").append(openHazardCount)
                    .append("，逾期=").append(overdueHazardCount)
                    .append("，已闭环=").append(closedHazardCount).append("\n");
            sb.append("巡检与设备：期内巡检=").append(periodInspectionCount)
                    .append("（异常=").append(abnormalInspectionCount)
                    .append("），设备总数=").append(equipmentTotal)
                    .append("（故障=").append(faultEquipmentCount)
                    .append("，维修中=").append(maintainingEquipmentCount).append("）");
            if (!recentWarnings.isEmpty()) {
                sb.append("\n期内代表性预警：").append(recentWarnings.stream().limit(5)
                        .map(w -> "(" + w.getWarningType() + " " + w.getWarningLevel()
                                + " " + w.getProcessStatus() + ")")
                        .collect(Collectors.joining("; ")));
            }
            return sb.toString();
        }
    }

    /** 报告生成用的单轮调用：不带 tools，失败返回 null 由上层降级 */
    private String callModel(String prompt) {
        if (!properties.isEnabled() || !StringUtils.hasText(properties.getApiKey())) {
            return null;
        }
        Map<String, Object> message = gateway.complete(
                List.of(Map.of("role", "user", "content", prompt)), Map.of());
        return message == null || message.get("content") == null
                ? null : String.valueOf(message.get("content"));
    }

    /** 系统提示：定死模型的行为边界，避免它自己算数或编数据 */
    private String systemPrompt(ReservoirEntity reservoir) {
        return "你是水库运行管理助手，服务对象是水库值班与管理人员。当前水库：" + reservoir.getReservoirName() + "。\n"
                + "规则（必须遵守）：\n"
                + "1. 涉及数值的问题（水位、雨量、库容、阈值、数量、时间）必须先调用提供的数据函数取数，不要凭记忆回答。\n"
                + "2. 只能引用函数返回的数值，不得自行加减、换算、四舍五入或外推；需要计算时调用对应函数。\n"
                + "3. 数据函数查不到就明确说未查到相关数据，不要猜测。\n"
                + "4. 函数返回里的说明字段已经写清了数据是否被截断、一共多少条，直接照它的意思表述，不要改说成未截断或数据完整。\n"
                + "5. 问分类数量时直接用函数返回的按类型统计、按等级统计、按状态统计，不要自己去数列表里各有几条。\n"
                + "6. 回答简洁，先给结论再给依据；建议要保守，并注明仅供参考、不替代现场判断。";
    }

    /** tools 声明：参数只给必要项，避免模型被过多可选参数诱导乱填 */
    private Map<String, Object> buildTools() {
        List<Map<String, Object>> definitions = List.of(
                tool(AiFunctions.RESERVOIR_OVERVIEW, "查询当前水库运行概况：最新水位、雨量、库容、预警与隐患在办数量", Map.of()),
                tool(AiFunctions.RECENT_MONITOR_DATA, "查询最近若干条监测数据明细",
                        Map.of("limit", prop("integer", "返回条数，1-20，默认10"))),
                tool(AiFunctions.TREND_HINT, "查询水位趋势与外推（复用系统趋势算法，返回坡度、外推水位与提前时长）",
                        Map.of("analysisHours", prop("integer", "分析窗口小时数，1-168，默认24"))),
                tool(AiFunctions.ACTIVE_WARNINGS, "查询当前未处理的预警",
                        Map.of("limit", prop("integer", "返回条数，1-20，默认10"))),
                tool(AiFunctions.OPEN_HAZARDS, "查询当前未闭环的隐患",
                        Map.of("limit", prop("integer", "返回条数，1-20，默认10"))),
                tool(AiFunctions.RECENT_INSPECTIONS, "查询近期巡检记录与状态统计",
                        Map.of("limit", prop("integer", "返回条数，1-20，默认10"))),
                tool(AiFunctions.EQUIPMENT_STATUS, "查询当前水库设备运行状态与故障/维修分布",
                        Map.of("limit", prop("integer", "返回条数，1-20，默认20"))));
        return Map.of("tools", definitions);
    }

    private Map<String, Object> tool(String name, String description, Map<String, Object> properties) {
        return Map.of("type", "function", "function", Map.of(
                "name", name,
                "description", description,
                "parameters", Map.of("type", "object", "properties", properties)));
    }

    private Map<String, Object> prop(String type, String description) {
        return Map.of("type", type, "description", description);
    }

    /**
     * 带 tools 的模型调用。返回模型的 message 对象（可能含 tool_calls），失败返回 null。
     * 异常处理与日志都在网关实现里，这里只做透传。
     */
    private Map<String, Object> callModelWithTools(List<Map<String, Object>> messages,
                                                   Map<String, Object> tools) {
        return gateway.complete(messages, tools);
    }

    private String toolName(Map<String, Object> toolCall) {
        Object function = toolCall.get("function");
        return function instanceof Map<?, ?> map ? String.valueOf(map.get("name")) : "";
    }

    /** 模型给的是 JSON 字符串，解析失败按空参数处理，让函数走默认值 */
    private Map<String, Object> toolArgs(Map<String, Object> toolCall) {
        Object function = toolCall.get("function");
        if (!(function instanceof Map<?, ?> map)) {
            return Map.of();
        }
        Object raw = map.get("arguments");
        if (raw instanceof Map<?, ?> args) {
            return (Map<String, Object>) args;
        }
        if (raw instanceof CharSequence text && StringUtils.hasText(text)) {
            try {
                return objectMapper.readValue(text.toString(), Map.class);
            } catch (Exception ignored) {
                return Map.of();
            }
        }
        return Map.of();
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception e) {
            return "{}";
        }
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> asList(Object value) {
        return value instanceof List<?> list ? (List<Map<String, Object>>) list : List.of();
    }

    private ReservoirEntity requireReservoir(Long reservoirId) {
        return reservoirRepository.findById(reservoirId)
                .orElseThrow(() -> new BusinessException(404, "水库不存在"));
    }
}
