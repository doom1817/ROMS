package com.reservoir.application.service;

import com.reservoir.domain.ai.model.valobj.AiFunctions;
import com.reservoir.domain.equipment.adapter.repository.IEquipmentRepository;
import com.reservoir.domain.equipment.model.entity.EquipmentEntity;
import com.reservoir.domain.inspection.adapter.repository.IHazardRepository;
import com.reservoir.domain.inspection.adapter.repository.IInspectionRepository;
import com.reservoir.domain.inspection.model.entity.HazardEntity;
import com.reservoir.domain.inspection.model.entity.InspectionEntity;
import com.reservoir.domain.monitor.adapter.repository.IMonitorDataRepository;
import com.reservoir.domain.monitor.adapter.repository.IWarningRepository;
import com.reservoir.domain.monitor.model.entity.MonitorDataEntity;
import com.reservoir.domain.monitor.model.entity.WarningEntity;
import com.reservoir.domain.monitor.model.valobj.TrendHintVO;
import com.reservoir.domain.reservoir.adapter.repository.IReservoirRepository;
import com.reservoir.domain.reservoir.model.entity.ReservoirEntity;
import com.reservoir.types.common.RoleCodes;
import com.reservoir.types.context.LoginUser;
import com.reservoir.types.enums.DictEnums;
import com.reservoir.types.exception.BusinessException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 智能问答的数据函数执行器：模型说要哪个函数，这里就去查库并返回结构化事实。
 *
 * <p>定位是"给模型的取数接口"，不是业务服务——不写库、不改状态、不生成结论。
 * 所有函数都强制限定在调用方传入的 reservoirId 上，模型无法通过参数越权查看别的水库；
 * 因此模型即使被提示词诱导，也只能拿到当前水库的数据。</p>
 *
 * <p>返回的是 Map 结构而非 DTO：模型只读 JSON，不需要类型契约；
 * 同时 {@code AnswerGrounding} 会遍历这个结构抽取数值作为事实池。</p>
 */
@Service
public class AiFunctionExecutor {

    /** 单次执行最多返回的明细行数，避免把大段数据塞进上下文 */
    private static final int MAX_ROWS = 20;

    private final IReservoirRepository reservoirRepository;
    private final IMonitorDataRepository monitorRepository;
    private final IWarningRepository warningRepository;
    private final IHazardRepository hazardRepository;
    private final TrendAppService trendAppService;
    private final IInspectionRepository inspectionRepository;
    private final IEquipmentRepository equipmentRepository;

    /** 保留五参构造，兼容既有单元测试 */
    public AiFunctionExecutor(IReservoirRepository reservoirRepository,
                              IMonitorDataRepository monitorRepository,
                              IWarningRepository warningRepository,
                              IHazardRepository hazardRepository,
                              TrendAppService trendAppService) {
        this(reservoirRepository, monitorRepository, warningRepository, hazardRepository,
                trendAppService, null, null);
    }

    @Autowired
    public AiFunctionExecutor(IReservoirRepository reservoirRepository,
                              IMonitorDataRepository monitorRepository,
                              IWarningRepository warningRepository,
                              IHazardRepository hazardRepository,
                              TrendAppService trendAppService,
                              IInspectionRepository inspectionRepository,
                              IEquipmentRepository equipmentRepository) {
        this.reservoirRepository = reservoirRepository;
        this.monitorRepository = monitorRepository;
        this.warningRepository = warningRepository;
        this.hazardRepository = hazardRepository;
        this.trendAppService = trendAppService;
        this.inspectionRepository = inspectionRepository;
        this.equipmentRepository = equipmentRepository;
    }

    /**
     * 执行一个函数调用。
     *
     * @param name        函数名，必须来自 {@link AiFunctions}
     * @param reservoirId 当前会话锁定的水库，不接受模型改写
     * @param args        模型给出的参数，只取白名单内的键
     */
    /**
     * 执行一个函数调用。
     *
     * @param name        函数名，必须来自 {@link AiFunctions}
     * @param reservoirId 当前会话锁定的水库，不接受模型改写
     * @param viewer      当前登录用户，用于把隐患查询收敛到本人数据范围
     * @param args        模型给出的参数，只取白名单内的键
     */
    public Object execute(String name, Long reservoirId, LoginUser viewer, Map<String, Object> args) {
        if (!AiFunctions.isKnown(name)) {
            throw new BusinessException(400, "不支持的数据函数：" + name);
        }
        return switch (name) {
            case AiFunctions.RESERVOIR_OVERVIEW -> overview(reservoirId, viewer);
            case AiFunctions.RECENT_MONITOR_DATA -> recentMonitorData(reservoirId, intArg(args, "limit", 10));
            case AiFunctions.TREND_HINT -> trendHint(reservoirId, intArg(args, "analysisHours", 24));
            case AiFunctions.ACTIVE_WARNINGS -> activeWarnings(reservoirId, intArg(args, "limit", 10));
            case AiFunctions.OPEN_HAZARDS -> openHazards(reservoirId, viewer, intArg(args, "limit", 10));
            case AiFunctions.RECENT_INSPECTIONS -> recentInspections(reservoirId, viewer, intArg(args, "limit", 10));
            case AiFunctions.EQUIPMENT_STATUS -> equipmentStatus(reservoirId, intArg(args, "limit", 20));
            default -> throw new BusinessException(400, "不支持的数据函数：" + name);
        };
    }

    private Map<String, Object> overview(Long reservoirId, LoginUser viewer) {
        ReservoirEntity reservoir = requireReservoir(reservoirId);
        Map<String, Object> fact = new LinkedHashMap<>();
        fact.put("水库名称", reservoir.getReservoirName());
        fact.put("正常蓄水位", reservoir.getNormalWaterLevel());
        fact.put("汛限水位", reservoir.getWarningWaterLevel());
        fact.put("预警雨量阈值", reservoir.getWarningRainfall());

        List<MonitorDataEntity> latest = monitorRepository.findPage(reservoirId, null, null, 0, 1);
        if (latest.isEmpty()) {
            fact.put("最新监测", "暂无监测数据");
        } else {
            MonitorDataEntity m = latest.get(0);
            Map<String, Object> monitor = new LinkedHashMap<>();
            monitor.put("监测时间", m.getMonitorTime());
            monitor.put("水位", m.getWaterLevel());
            monitor.put("雨量", m.getRainfall());
            monitor.put("库容", m.getStorageCapacity());
            fact.put("最新监测", monitor);
        }
        fact.put("未处理预警数", warningRepository.countPage(reservoirId,
                DictEnums.WarningProcessStatus.UNPROCESSED.getCode(), null, null, null));
        fact.put("未闭环隐患数", hazardRepository.countOpen(reservoirId,
                viewer == null ? null : viewer.id(), isInspector(viewer)));
        return fact;
    }

    private Map<String, Object> recentMonitorData(Long reservoirId, int limit) {
        requireReservoir(reservoirId);
        int want = clamp(limit);
        List<MonitorDataEntity> rows = monitorRepository.findPage(reservoirId, null, null, 0, want);
        Map<String, Object> fact = new LinkedHashMap<>();
        fact.put("条数", rows.size());
        fact.put("请求条数", want);
        // 模型可能问"最近 50 条"而这里只取了上限 20 条，必须如实告知被截断，
        // 否则回答会让人误以为这就是全部数据。用整句结论而不是布尔值，
        // 因为模型看到 已截断=true 仍可能说成"未截断"，语义要写死。
        fact.put("说明", want < limit
                ? "系统单次最多返回" + want + "条，请求的" + limit + "条未全部返回，以下仅为其中一部分"
                : "请求的" + want + "条已全部返回");
        fact.put("数据", rows.stream().map(m -> {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("监测时间", m.getMonitorTime());
            row.put("水位", m.getWaterLevel());
            row.put("雨量", m.getRainfall());
            row.put("库容", m.getStorageCapacity());
            row.put("数据来源", m.getDataSource());
            return row;
        }).toList());
        return fact;
    }

    private Map<String, Object> trendHint(Long reservoirId, int analysisHours) {
        requireReservoir(reservoirId);
        // 参数夹到算法允许的区间内，避免模型给出 0 或 10000 触发 400 让整轮问答失败
        int hours = Math.min(Math.max(analysisHours, 1), 168);
        TrendHintVO trend = trendAppService.estimate(reservoirId, hours, null);
        Map<String, Object> fact = new LinkedHashMap<>();
        fact.put("可估算", trend.estimable());
        fact.put("分析窗口小时", hours);
        if (!trend.estimable()) {
            fact.put("原因", trend.reasonText());
            return fact;
        }
        fact.put("策略", trend.strategy());
        fact.put("样本数", trend.sampleCount());
        fact.put("当前水位", trend.currentWaterLevel());
        fact.put("外推水位", trend.forecastWaterLevel());
        fact.put("汛限水位", trend.warningWaterLevel());
        fact.put("提前小时", trend.leadHours());
        fact.put("坡率", trend.slope());
        fact.put("拟合优度", trend.rSquared());
        fact.put("窗口开始", trend.windowStart());
        fact.put("窗口结束", trend.windowEnd());
        return fact;
    }

    private Map<String, Object> activeWarnings(Long reservoirId, int limit) {
        requireReservoir(reservoirId);
        int want = clamp(limit);
        List<WarningEntity> rows = warningRepository.findPage(
                reservoirId, DictEnums.WarningProcessStatus.UNPROCESSED.getCode(),
                null, null, null, 0, want);
        Map<String, Object> fact = new LinkedHashMap<>();
        fact.put("条数", rows.size());
        // 给模型一个"总共有多少"，它才能说出"共 X 条，以下列出前 N 条"
        long total = warningRepository.countPage(reservoirId,
                DictEnums.WarningProcessStatus.UNPROCESSED.getCode(), null, null, null);
        fact.put("未处理总数", total);
        fact.put("已截断", rows.size() < total);
        fact.put("说明", rows.size() < total
                ? "未处理预警共" + total + "条，此处只列出前" + rows.size() + "条"
                : "未处理预警共" + total + "条，已全部列出");
        // 模型常被问"按类型分几条"，不给分组它就会自己数，数出来的数字过不了核对
        Map<String, Long> byType = rows.stream().collect(Collectors.groupingBy(
                w -> String.valueOf(w.getWarningType()), LinkedHashMap::new, Collectors.counting()));
        fact.put("按类型统计", byType);
        fact.put("数据", rows.stream().map(w -> {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("预警类型", w.getWarningType());
            row.put("预警等级", w.getWarningLevel());
            row.put("预警值", w.getWarningValue());
            row.put("阈值", w.getWarningThreshold());
            row.put("内容", w.getWarningContent());
            row.put("生成时间", w.getCreateTime());
            return row;
        }).toList());
        return fact;
    }

    private Map<String, Object> openHazards(Long reservoirId, LoginUser viewer, int limit) {
        requireReservoir(reservoirId);
        Long viewerId = viewer == null ? null : viewer.id();
        boolean inspectorScope = isInspector(viewer);
        List<HazardEntity> rows = hazardRepository.findOpenPage(
                reservoirId, viewerId, inspectorScope, 0, clamp(limit));
        Map<String, Object> fact = new LinkedHashMap<>();
        fact.put("条数", rows.size());
        long total = hazardRepository.countOpen(reservoirId, viewerId, inspectorScope);
        fact.put("未闭环总数", total);
        fact.put("已截断", rows.size() < total);
        fact.put("说明", rows.size() < total
                ? "未闭环隐患共" + total + "条，此处只列出前" + rows.size() + "条"
                : "未闭环隐患共" + total + "条，已全部列出");
        // 同预警：按等级与处理状态给出计数，避免模型自己数
        fact.put("按等级统计", rows.stream().collect(Collectors.groupingBy(
                h -> String.valueOf(h.getHazardLevel()), LinkedHashMap::new, Collectors.counting())));
        fact.put("按状态统计", rows.stream().collect(Collectors.groupingBy(
                h -> String.valueOf(h.getProcessStatus()), LinkedHashMap::new, Collectors.counting())));
        fact.put("数据", rows.stream().map(h -> {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("隐患标题", h.getHazardTitle());
            row.put("等级", h.getHazardLevel());
            row.put("处理状态", h.getProcessStatus());
            row.put("位置", h.getLocation());
            row.put("期限", h.getDueDate() == null ? null : h.getDueDate().toString());
            row.put("上报时间", h.getReportTime());
            return row;
        }).toList());
        return fact;
    }

    /** 近期巡检记录：INSPECTOR 仅限本人巡检记录，与 InspectionAppService 口径一致 */
    private Map<String, Object> recentInspections(Long reservoirId, LoginUser viewer, int limit) {
        requireReservoir(reservoirId);
        if (inspectionRepository == null) {
            return Map.of("说明", "当前环境未装配巡检查询能力");
        }
        Long effectiveInspectorId = isInspector(viewer) ? viewer.id() : null;
        int want = clamp(limit);
        List<InspectionEntity> rows = inspectionRepository.findPage(
                reservoirId, effectiveInspectorId, null, null, null, 0, want);
        long total = inspectionRepository.countPage(
                reservoirId, effectiveInspectorId, null, null, null);
        Map<String, Object> fact = new LinkedHashMap<>();
        fact.put("条数", rows.size());
        fact.put("巡检总数", total);
        fact.put("已截断", rows.size() < total);
        fact.put("说明", rows.size() < total
                ? "巡检记录共" + total + "条，此处只列出最近" + rows.size() + "条"
                : "巡检记录共" + total + "条，已全部列出");
        fact.put("按状态统计", rows.stream().collect(Collectors.groupingBy(
                i -> String.valueOf(i.getStatus()), LinkedHashMap::new, Collectors.counting())));
        fact.put("数据", rows.stream().map(i -> {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("巡检时间", i.getInspectionTime());
            row.put("状态", i.getStatus());
            row.put("巡检内容", i.getInspectionContent());
            row.put("巡检结果", i.getInspectionResult());
            return row;
        }).toList());
        return fact;
    }

    /** 设备健康状态：所有角色可读，返回当前水库设备按状态分布与明细 */
    private Map<String, Object> equipmentStatus(Long reservoirId, int limit) {
        requireReservoir(reservoirId);
        if (equipmentRepository == null) {
            return Map.of("说明", "当前环境未装配设备查询能力");
        }
        int want = clamp(limit);
        List<EquipmentEntity> rows = equipmentRepository.findPage(reservoirId, null, null, 0, want);
        long total = equipmentRepository.countPage(reservoirId, null, null);
        Map<String, Long> byStatus = new LinkedHashMap<>();
        for (DictEnums.EquipmentStatus st : DictEnums.EquipmentStatus.values()) {
            byStatus.put(st.getCode(), equipmentRepository.countPage(reservoirId, null, st.getCode()));
        }
        Map<String, Object> fact = new LinkedHashMap<>();
        fact.put("设备总数", total);
        fact.put("按状态统计", byStatus);
        fact.put("条数", rows.size());
        fact.put("已截断", rows.size() < total);
        fact.put("说明", rows.size() < total
                ? "设备共" + total + "台，此处只列出前" + rows.size() + "台；按状态统计为当前水库全量统计"
                : "设备共" + total + "台，已全部列出");
        fact.put("数据", rows.stream().map(e -> {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("设备名称", e.getEquipmentName());
            row.put("设备类型", e.getEquipmentType());
            row.put("安装位置", e.getLocation());
            row.put("状态", e.getStatus());
            row.put("最近维护日期", e.getLastMaintenanceDate() == null ? null : e.getLastMaintenanceDate().toString());
            return row;
        }).toList());
        return fact;
    }

    private ReservoirEntity requireReservoir(Long reservoirId) {
        return reservoirRepository.findById(reservoirId)
                .orElseThrow(() -> new BusinessException(404, "水库不存在"));
    }

    /** INSPECTOR 只看本人上报或被指派的隐患，与 HazardAppService 的数据范围保持一致 */
    private boolean isInspector(LoginUser viewer) {
        return viewer != null && RoleCodes.INSPECTOR.equals(viewer.roleCode());
    }

    private int clamp(int limit) {
        return Math.min(Math.max(limit, 1), MAX_ROWS);
    }

    /** 模型参数是 JSON，可能是 Integer 也可能是字符串，统一转换并容错 */
    private int intArg(Map<String, Object> args, String key, int fallback) {
        if (args == null) {
            return fallback;
        }
        Object raw = args.get(key);
        if (raw instanceof Number number) {
            return number.intValue();
        }
        if (raw instanceof CharSequence text) {
            try {
                return Integer.parseInt(text.toString().trim());
            } catch (NumberFormatException ignored) {
                return fallback;
            }
        }
        return fallback;
    }
}
