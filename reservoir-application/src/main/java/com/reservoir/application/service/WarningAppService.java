package com.reservoir.application.service;

import com.reservoir.api.dto.VoidRequest;
import com.reservoir.api.dto.WarningProcessRequest;
import com.reservoir.domain.inspection.adapter.repository.IHazardRepository;
import com.reservoir.domain.inspection.model.entity.HazardEntity;
import com.reservoir.domain.monitor.adapter.repository.IWarningRepository;
import com.reservoir.domain.monitor.model.entity.MonitorDataEntity;
import com.reservoir.domain.monitor.model.entity.WarningEntity;
import com.reservoir.domain.monitor.model.valobj.TrendHintVO;
import com.reservoir.domain.monitor.service.WarningRule;
import com.reservoir.domain.reservoir.model.entity.ReservoirEntity;
import com.reservoir.types.common.PageResult;
import com.reservoir.types.context.LoginUser;
import com.reservoir.types.context.OperationLogContext;
import com.reservoir.types.enums.DictEnums;
import com.reservoir.types.exception.BusinessException;
import com.reservoir.types.annotations.OperationLog;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;

/**
 * 预警应用服务：阈值判警由 {@link WarningRule} 完成，本类只负责
 * "删旧未处理 → 按规则重建 → 落库"的编排与事务。
 * 去重口径：同一监测数据同类型最多一条未处理预警，已处理预警保留为历史。
 */
@Service
public class WarningAppService {

    private static final Set<String> ALLOWED_DECISIONS = Set.of(
            DictEnums.WarningProcessDecision.PROCESSED.getCode(),
            DictEnums.WarningProcessDecision.NO_NEED.getCode(),
            DictEnums.WarningProcessDecision.TRANSFER.getCode());

    private static final Set<String> ALLOWED_HAZARD_LEVELS = Set.of(
            DictEnums.HazardLevel.GENERAL.getCode(),
            DictEnums.HazardLevel.MAJOR.getCode(),
            DictEnums.HazardLevel.CRITICAL.getCode());

    private final IWarningRepository warningRepository;
    private final TrendAppService trendAppService;
    private final IHazardRepository hazardRepository;

    /** 持续越限防刷屏冷却窗口（小时）：窗口内同水库同类型未处理预警合并累计，0 表示关闭折叠 */
    @Value("${reservoir.warning.cooldown-hours:6}")
    private int cooldownHours = 6;

    public WarningAppService(IWarningRepository warningRepository,
                             TrendAppService trendAppService,
                             IHazardRepository hazardRepository) {
        this.warningRepository = warningRepository;
        this.trendAppService = trendAppService;
        this.hazardRepository = hazardRepository;
    }

    /** 监测数据新增/修改后重算预警：先删该数据未处理预警，再按最新值与二级阈值重建（支持冷却窗口防刷屏折叠） */
    public void recomputeForMonitorData(MonitorDataEntity data, ReservoirEntity reservoir) {
        warningRepository.deleteUnprocessedByMonitorDataId(data.getId());
        List<WarningEntity> warnings = WarningRule.evaluate(
                data, reservoir.getWarningWaterLevel(),
                reservoir.getGuaranteeWaterLevel(), reservoir.getWarningRainfall());
        for (WarningEntity warning : warnings) {
            if (cooldownHours > 0) {
                LocalDateTime since = LocalDateTime.now().minusHours(cooldownHours);
                var existing = warningRepository.findLatestUnprocessedSince(
                        reservoir.getId(), warning.getWarningType(), since);
                if (existing.isPresent()) {
                    WarningEntity active = existing.get();
                    active.mergeSustainedTrigger(
                            warning.getWarningValue(), warning.getWarningThreshold(),
                            warning.getWarningLevel(), warning.getWarningContent(),
                            data.getId(), data.getMonitorTime());
                    warningRepository.save(active);
                    continue;
                }
            }
            warningRepository.save(warning);
        }
    }

    /**
     * 趋势提示落库出口：与实时查询调用同一个估计算法，满足触发条件才写入 warning_record。
     * 去重由仓储保证——同一监测数据同一类型最多一条未处理记录。
     */
    public void recomputeTrendHint(MonitorDataEntity data, ReservoirEntity reservoir) {
        TrendHintVO hint = trendAppService.estimate(reservoir.getId(), null, null);
        if (!hint.estimable() || hint.leadHours() == null || !hint.shouldPersist()) {
            return;
        }
        // 历史补录不得错绑当前趋势：数据须有水位，且时刻落在本次估计窗口内（不早于窗口起点）
        if (data.getWaterLevel() == null || data.getMonitorTime() == null
                || hint.windowStart() == null || data.getMonitorTime().isBefore(hint.windowStart())) {
            return;
        }
        if (warningRepository.existsUnprocessed(data.getId(), DictEnums.WarningType.TREND)) {
            return;
        }
        long hours = hint.windowStart() == null || hint.windowEnd() == null
                ? 24 : Duration.between(hint.windowStart(), hint.windowEnd()).toHours();
        String fit = "LINEAR_FALLBACK".equals(hint.strategy()) ? "线性拟合（曲率退化）" : "二次拟合";
        String confidence = "GENERAL".equals(hint.riskLevel()) ? "，估计区间存在不确定性" : "";
        String content = String.format(
                "按近 %d 小时变化趋势（+%s m/h，%s），预计约 %d 小时后水位达到 %s m，接近警戒水位 %s m%s",
                hours, hint.slope(), fit,
                hint.leadHours(), hint.forecastWaterLevel(), hint.warningWaterLevel(), confidence);
        warningRepository.save(new WarningEntity(
                reservoir.getId(), data.getId(), DictEnums.WarningType.TREND.getCode(),
                hint.forecastWaterLevel(), hint.warningWaterLevel(),
                DictEnums.WarningLevel.HINT.getCode(), content));
    }

    public void deleteUnprocessedByMonitorDataId(Long monitorDataId) {
        warningRepository.deleteUnprocessedByMonitorDataId(monitorDataId);
    }

    public PageResult<WarningEntity> page(Long reservoirId, String processStatus, String warningType,
                                          LocalDateTime startTime, LocalDateTime endTime,
                                          long current, long size) {
        if (startTime != null && endTime != null && startTime.isAfter(endTime)) {
            throw new BusinessException(400, "开始时间不能晚于结束时间");
        }
        int offset = (int) Math.max(0, (current - 1) * size);
        List<WarningEntity> records = warningRepository.findPage(
                reservoirId, processStatus, warningType, startTime, endTime, offset, (int) size);
        long total = warningRepository.countPage(
                reservoirId, processStatus, warningType, startTime, endTime);
        return new PageResult<>(records, total, current, size);
    }

    /**
     * 处置预警（P2 扩展）：decision 缺省"已处理"兼容旧请求体；
     * 无需处理时 result 必填（记录不处理原因）；转隐患在同一事务内创建隐患记录并回填 hazard_id。
     * 重复处置抛 409，由领域实体保证状态不变量。
     */
    @Transactional
    @OperationLog(module = "预警", action = "处置", targetType = "WARNING", targetIdParam = "id")
    public void process(Long id, WarningProcessRequest request, LoginUser handler) {
        WarningEntity warning = warningRepository.findById(id)
                .orElseThrow(() -> new BusinessException(404, "预警不存在"));
        if (warning.isVoided()) {
            throw new BusinessException(409, "预警已作废，不可处置");
        }
        VersionGuard.check(warning.getVersion(), request.version());
        String decision = request.decision() == null || request.decision().isBlank()
                ? DictEnums.WarningProcessDecision.PROCESSED.getCode() : request.decision();
        if (!ALLOWED_DECISIONS.contains(decision)) {
            throw new BusinessException(400, "处理方式只允许：已处理、无需处理、转隐患");
        }

        switch (decision) {
            case "转隐患" -> {
                String title = request.hazardTitle();
                if (title == null || title.isBlank()) {
                    throw new BusinessException(400, "转隐患时必须填写隐患标题");
                }
                String level = request.hazardLevel() == null || request.hazardLevel().isBlank()
                        ? DictEnums.HazardLevel.GENERAL.getCode() : request.hazardLevel();
                if (!ALLOWED_HAZARD_LEVELS.contains(level)) {
                    throw new BusinessException(400, "隐患等级只允许：一般、较大、重大");
                }
                if (request.result() != null && request.result().length() > 500) {
                    throw new BusinessException(400, "处理结果不能超过500字");
                }
                // 单事务：先建隐患（reporter 取处置人、状态待处理、来源记为 WARNING），再回填预警并关闭
                HazardEntity hazard = new HazardEntity(
                        warning.getReservoirId(), handler.id(), title,
                        warning.getWarningContent(), level, null);
                hazard.setSourceType("WARNING");
                HazardEntity saved = hazardRepository.save(hazard);
                // 转隐患时 result 可选：空则写真实结论（转出的隐患编号），不虚构处置事实
                String result = request.result() == null || request.result().isBlank()
                        ? "转隐患跟进（隐患 #" + saved.getId() + "）" : request.result();
                warning.process(handler.id(), result);
                warning.setProcessDecision(DictEnums.WarningProcessDecision.TRANSFER.getCode());
                warning.setHazardId(saved.getId());
                OperationLogContext.append("处理方式 转隐患，生成隐患 #" + saved.getId());
            }
            case "无需处理" -> {
                if (request.result() == null || request.result().isBlank()) {
                    throw new BusinessException(400, "选择无需处理时必须填写原因");
                }
                warning.process(handler.id(), request.result());
                warning.setProcessDecision(DictEnums.WarningProcessDecision.NO_NEED.getCode());
                OperationLogContext.append("处理方式 无需处理");
            }
            default -> {
                if (request.result() == null || request.result().isBlank()) {
                    throw new BusinessException(400, "处理结果不能为空");
                }
                warning.process(handler.id(), request.result());
                warning.setProcessDecision(DictEnums.WarningProcessDecision.PROCESSED.getCode());
                OperationLogContext.append("处理方式 已处理");
            }
        }
        warningRepository.save(warning);
        OperationLogContext.record("状态", "未处理", "已处理");
        OperationLogContext.record("处理结果", null, warning.getProcessResult());
    }

    /** 逻辑作废（P1a）：误报预警保留证据，列表与统计不再计入 */
    @Transactional
    @OperationLog(module = "预警", action = "作废", targetType = "WARNING", targetIdParam = "id")
    public void voidWarning(Long id, VoidRequest request, LoginUser operator) {
        WarningEntity warning = warningRepository.findById(id)
                .orElseThrow(() -> new BusinessException(404, "预警不存在"));
        warning.voidIt(operator.id(), request.reason());
        warningRepository.save(warning);
        OperationLogContext.record("状态", null, "已作废");
        OperationLogContext.record("作废原因", null, request.reason());
    }
}
