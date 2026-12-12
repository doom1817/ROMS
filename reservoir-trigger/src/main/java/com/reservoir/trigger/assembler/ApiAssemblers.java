package com.reservoir.trigger.assembler;

import com.reservoir.api.dto.AiReportResponse;
import com.reservoir.api.dto.EquipmentMaintenanceResponse;
import com.reservoir.api.dto.EquipmentResponse;
import com.reservoir.api.dto.HazardResponse;
import com.reservoir.api.dto.InspectionItemResponse;
import com.reservoir.api.dto.InspectionResponse;
import com.reservoir.api.dto.MonitorDataResponse;
import com.reservoir.api.dto.MonitorStatisticsResponse;
import com.reservoir.api.dto.TrendHintResponse;
import com.reservoir.api.dto.WarningResponse;
import com.reservoir.domain.ai.model.entity.AiReportEntity;
import com.reservoir.domain.equipment.model.entity.EquipmentEntity;
import com.reservoir.domain.equipment.model.entity.MaintenanceEntity;
import com.reservoir.domain.inspection.model.entity.HazardEntity;
import com.reservoir.domain.inspection.model.entity.InspectionEntity;
import com.reservoir.domain.inspection.model.entity.InspectionItemEntity;
import com.reservoir.domain.monitor.model.entity.MonitorDataEntity;
import com.reservoir.domain.monitor.model.entity.WarningEntity;
import com.reservoir.domain.monitor.model.valobj.MonitorStatisticsVO;
import com.reservoir.domain.monitor.model.valobj.TrendHintVO;
import com.reservoir.types.common.PageResult;

import java.util.List;
import java.util.function.Function;

/**
 * 领域对象 → 响应 DTO 的统一转换器。
 * <p>放在 trigger 层，保证 domain 不依赖 api；应用服务只返回领域实体或分页包装，
 * 由本类在出站前统一转成对外契约，避免各 Controller 各写一遍字段映射。
 */
public final class ApiAssemblers {

    private ApiAssemblers() {
    }

    public static MonitorDataResponse toMonitorDataResponse(MonitorDataEntity e) {
        return new MonitorDataResponse(e.getId(), e.getReservoirId(), e.getMonitorTime(),
                e.getWaterLevel(), e.getRainfall(), e.getStorageCapacity(),
                e.getDataSource(), e.getRemark(), e.getCreateTime(), e.getVersion());
    }

    public static MonitorStatisticsResponse toStatisticsResponse(MonitorStatisticsVO vo) {
        return new MonitorStatisticsResponse(vo.dataCount(), vo.maxWaterLevel(), vo.averageRainfall());
    }

    public static TrendHintResponse toTrendHintResponse(TrendHintVO v) {
        return new TrendHintResponse(v.estimable(), v.reasonCode(), v.reasonText(), v.strategy(),
                v.slope(), v.intercept(), v.curvature(), v.rSquared(), v.sampleCount(),
                v.windowStart(), v.windowEnd(), v.currentWaterLevel(), v.forecastWaterLevel(),
                v.intervalLower(), v.intervalUpper(), v.warningWaterLevel(), v.leadHours(),
                v.riskLevel());
    }

    public static WarningResponse toWarningResponse(WarningEntity e) {
        return new WarningResponse(e.getId(), e.getReservoirId(), e.getMonitorDataId(),
                e.getWarningType(), e.getWarningValue(), e.getWarningThreshold(),
                e.getWarningLevel(), e.getWarningContent(), e.getProcessStatus(),
                e.getHandlerId(), e.getProcessResult(), e.getCreateTime(), e.getProcessTime(),
                e.getHazardId(), e.getProcessDecision(), e.getVersion(),
                e.getTriggerCount(), e.getLastTriggerTime());
    }

    public static HazardResponse toHazardResponse(HazardEntity e) {
        return new HazardResponse(e.getId(), e.getReservoirId(), e.getReporterId(),
                e.getHazardTitle(), e.getHazardContent(), e.getHazardLevel(),
                e.getLocation(),
                e.getProcessStatus(), e.getHandlerId(), e.getHandleResult(),
                e.getReportTime(), e.getHandleTime(),
                e.getPriority(), e.getAssigneeId(), e.getAssignTime(), e.getDueDate(),
                e.getSubmitTime(), e.getRecheckId(), e.getRecheckTime(),
                e.getRecheckResult(), e.getRecheckPassed(), e.getCloseType(), e.getVersion(),
                e.getSourceType(), e.getInspectionId());
    }

    public static InspectionResponse toInspectionResponse(InspectionEntity e) {
        return toInspectionResponse(e, List.of());
    }

    /** 列表接口不带检查项明细，传空集合避免前端额外判空 */
    public static InspectionResponse toInspectionResponse(InspectionEntity e,
                                                          List<InspectionItemEntity> items) {
        return new InspectionResponse(e.getId(), e.getReservoirId(), e.getInspectorId(),
                e.getInspectionTime(), e.getInspectionContent(), e.getInspectionResult(),
                e.getStatus(), e.getAttachmentUrl(), e.getCreateTime(),
                items == null ? List.of() : items.stream()
                        .map(ApiAssemblers::toInspectionItemResponse).toList(),
                e.getVersion());
    }

    public static InspectionItemResponse toInspectionItemResponse(InspectionItemEntity e) {
        return new InspectionItemResponse(e.getId(), e.getItemType(), e.getResult(),
                e.getLocation(), e.getDescription());
    }

    public static EquipmentResponse toEquipmentResponse(EquipmentEntity e) {
        return new EquipmentResponse(e.getId(), e.getReservoirId(), e.getEquipmentName(),
                e.getEquipmentType(), e.getLocation(), e.getStatus(), e.getPurchaseDate(),
                e.getLastMaintenanceDate(), e.getDescription(), e.getCreateTime());
    }

    public static EquipmentMaintenanceResponse toMaintenanceResponse(MaintenanceEntity e) {
        return new EquipmentMaintenanceResponse(e.getId(), e.getEquipmentId(),
                e.getMaintenanceTime(), e.getMaintenanceContent(), e.getMaintenancePerson(),
                e.getMaintenanceCost(), e.getRemark(), e.getCreateTime());
    }

    public static AiReportResponse toAiReportResponse(AiReportEntity e) {
        return new AiReportResponse(e.getId(), e.getReservoirId(), e.getReportTitle(),
                e.getReportType(), e.getReportContent(), e.getGeneratedBy(), e.getCreateTime());
    }

    /** 分页结果逐项转换，保留 total/current/size */
    public static <E, R> PageResult<R> toPage(PageResult<E> source, Function<E, R> mapper) {
        return new PageResult<>(
                source.records().stream().map(mapper).toList(),
                source.total(), source.current(), source.size());
    }
}
