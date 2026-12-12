package com.reservoir.application.service;

import com.reservoir.api.dto.HazardCreateRequest;
import com.reservoir.api.dto.HazardAssignRequest;
import com.reservoir.api.dto.HazardProcessRequest;
import com.reservoir.api.dto.HazardRecheckRequest;
import com.reservoir.api.dto.HazardSubmitRequest;
import com.reservoir.api.dto.VoidRequest;
import com.reservoir.domain.inspection.adapter.repository.IHazardRepository;
import com.reservoir.domain.inspection.adapter.repository.IInspectionRepository;
import com.reservoir.domain.inspection.model.entity.HazardEntity;
import com.reservoir.domain.inspection.model.entity.InspectionEntity;
import com.reservoir.domain.reservoir.adapter.repository.IReservoirRepository;
import com.reservoir.domain.user.adapter.repository.IUserRepository;
import com.reservoir.domain.user.model.entity.SysUserEntity;
import com.reservoir.types.common.PageResult;
import com.reservoir.types.common.RoleCodes;
import com.reservoir.types.context.LoginUser;
import com.reservoir.types.context.OperationLogContext;
import com.reservoir.types.enums.DictEnums;
import com.reservoir.types.exception.BusinessException;
import com.reservoir.types.annotations.OperationLog;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;
import java.util.Set;

/**
 * 隐患应用服务：上报人/处理人由服务端绑定当前登录用户；
 * 状态流转委托 {@link HazardEntity#transitTo}（状态模式），本类只管编排与数据范围。
 * INSPECTOR 只能查看本人上报的记录，越权访问与不存在同样返回 404，不泄露记录存在性。
 */
@Service
public class HazardAppService {

    private static final Set<String> ALLOWED_LEVELS = Set.of(
            DictEnums.HazardLevel.GENERAL.getCode(),
            DictEnums.HazardLevel.MAJOR.getCode(),
            DictEnums.HazardLevel.CRITICAL.getCode());

    private static final String STATUS_PROCESSED =
            DictEnums.HazardProcessStatus.PROCESSED.getCode();
    private static final String STATUS_PROCESSING =
            DictEnums.HazardProcessStatus.PROCESSING.getCode();

    private static final Set<String> ALLOWED_PRIORITIES = Set.of(
            DictEnums.HazardPriority.GENERAL.getCode(),
            DictEnums.HazardPriority.URGENT.getCode());

    private final IHazardRepository hazardRepository;
    private final IReservoirRepository reservoirRepository;
    private final FileAppService fileAppService;
    private final IUserRepository userRepository;
    private final IInspectionRepository inspectionRepository;

    /** 兼容旧单测的四参构造 */
    public HazardAppService(IHazardRepository hazardRepository,
                            IReservoirRepository reservoirRepository,
                            FileAppService fileAppService,
                            IUserRepository userRepository) {
        this(hazardRepository, reservoirRepository, fileAppService, userRepository, null);
    }

    @Autowired
    public HazardAppService(IHazardRepository hazardRepository,
                            IReservoirRepository reservoirRepository,
                            FileAppService fileAppService,
                            IUserRepository userRepository,
                            IInspectionRepository inspectionRepository) {
        this.hazardRepository = hazardRepository;
        this.reservoirRepository = reservoirRepository;
        this.fileAppService = fileAppService;
        this.userRepository = userRepository;
        this.inspectionRepository = inspectionRepository;
    }

    public PageResult<HazardEntity> page(Long reservoirId, String hazardLevel, String processStatus,
                                         Long assigneeId, boolean overdueOnly,
                                         long current, long size, LoginUser viewer) {
        if (reservoirId != null && reservoirRepository.findById(reservoirId).isEmpty()) {
            throw new BusinessException(404, "水库不存在");
        }
        boolean inspectorScope = RoleCodes.INSPECTOR.equals(viewer.roleCode());
        int offset = (int) Math.max(0, (current - 1) * size);
        List<HazardEntity> records = hazardRepository.findPage(
                reservoirId, hazardLevel, processStatus, viewer.id(), inspectorScope,
                assigneeId, overdueOnly, offset, (int) size);
        long total = hazardRepository.countPage(
                reservoirId, hazardLevel, processStatus, viewer.id(), inspectorScope,
                assigneeId, overdueOnly);
        return new PageResult<>(records, total, current, size);
    }

    public HazardEntity detail(Long id, LoginUser viewer) {
        HazardEntity hazard = hazardRepository.findById(id)
                .orElseThrow(() -> new BusinessException(404, "隐患记录不存在"));
        if (RoleCodes.INSPECTOR.equals(viewer.roleCode())
                && !viewer.id().equals(hazard.getReporterId())
                && !viewer.id().equals(hazard.getAssigneeId())) {
            throw new BusinessException(404, "隐患记录不存在");
        }
        return hazard;
    }

    @Transactional
    @OperationLog(module = "隐患", action = "上报", targetType = "HAZARD", targetIdSpel = "#result.id")
    public HazardEntity create(HazardCreateRequest request, LoginUser reporter) {
        if (reservoirRepository.findById(request.reservoirId()).isEmpty()) {
            throw new BusinessException(404, "水库不存在");
        }
        String level = isBlank(request.hazardLevel())
                ? DictEnums.HazardLevel.GENERAL.getCode() : request.hazardLevel();
        if (!ALLOWED_LEVELS.contains(level)) {
            throw new BusinessException(400, "隐患等级只允许：一般、较大、重大");
        }
        HazardEntity hazard = new HazardEntity(
                request.reservoirId(),
                reporter.id(),
                request.hazardTitle(),
                request.hazardContent(),
                level,
                request.location());
        if (request.inspectionId() != null) {
            if (inspectionRepository == null) {
                throw new BusinessException(400, "当前环境不支持关联巡检记录");
            }
            InspectionEntity inspection = inspectionRepository.findById(request.inspectionId())
                    .orElseThrow(() -> new BusinessException(404, "来源巡检记录不存在"));
            if (RoleCodes.INSPECTOR.equals(reporter.roleCode())
                    && !reporter.id().equals(inspection.getInspectorId())) {
                throw new BusinessException(404, "来源巡检记录不存在");
            }
            if (inspection.isVoided()) {
                throw new BusinessException(409, "来源巡检记录已作废，不可关联");
            }
            if (!request.reservoirId().equals(inspection.getReservoirId())) {
                throw new BusinessException(400, "隐患与来源巡检记录的所属水库不一致");
            }
            hazard.setSourceType("INSPECTION");
            hazard.setInspectionId(inspection.getId());
        }
        HazardEntity saved = hazardRepository.save(hazard);
        fileAppService.bind("HAZARD", saved.getId(), request.attachmentIds());
        OperationLogContext.record("标题", null, saved.getHazardTitle());
        OperationLogContext.record("等级", null, saved.getHazardLevel());
        return saved;
    }

    /** 分派或重新分派：待处理→处理中、处理中→处理中 */
    @Transactional
    @OperationLog(module = "隐患", action = "分派", targetType = "HAZARD", targetIdParam = "id")
    public void assign(Long id, HazardAssignRequest request, LoginUser operator) {
        requireManager(operator);
        if (request.priority() != null && !request.priority().isBlank()
                && !ALLOWED_PRIORITIES.contains(request.priority())) {
            throw new BusinessException(400, "内部优先级只允许：一般、紧急");
        }
        HazardEntity hazard = requireHazard(id);
        requireNotVoided(hazard);
        VersionGuard.check(hazard.getVersion(), request.version());
        if (request.dueDate().isBefore(LocalDate.now())) {
            throw new BusinessException(400, "办理期限不能早于今天");
        }
        SysUserEntity assignee = userRepository.findById(request.assigneeId())
                .orElseThrow(() -> new BusinessException(400, "责任人不存在"));
        if (assignee.getStatus() == null || assignee.getStatus() != 1) {
            throw new BusinessException(400, "责任人必须是启用用户");
        }
        String beforeStatus = hazard.getProcessStatus();
        Long beforeAssignee = hazard.getAssigneeId();
        LocalDate beforeDue = hazard.getDueDate();
        String beforePriority = hazard.getPriority();
        hazard.assign(request.assigneeId(), request.dueDate(), request.priority());
        hazardRepository.save(hazard);

        if (!beforeStatus.equals(hazard.getProcessStatus())) {
            OperationLogContext.record("状态", beforeStatus, hazard.getProcessStatus());
        }
        if (!request.assigneeId().equals(beforeAssignee)) {
            OperationLogContext.record("责任人", beforeAssignee, request.assigneeId());
        }
        if (!request.dueDate().equals(beforeDue)) {
            OperationLogContext.record("办理期限", beforeDue, request.dueDate());
        }
        if (hazard.getPriority() != null && !hazard.getPriority().equals(beforePriority)) {
            OperationLogContext.record("优先级", beforePriority, hazard.getPriority());
        }
    }

    /** 责任人提交处理结果：处理中→待复核 */
    @Transactional
    @OperationLog(module = "隐患", action = "提交处理", targetType = "HAZARD", targetIdParam = "id")
    public void submit(Long id, HazardSubmitRequest request, LoginUser operator) {
        HazardEntity hazard = requireHazard(id);
        requireNotVoided(hazard);
        if (!isManager(operator)
                && (hazard.getAssigneeId() == null || !hazard.getAssigneeId().equals(operator.id()))) {
            throw new BusinessException(403, "只有责任人本人或管理员可以提交处理");
        }
        VersionGuard.check(hazard.getVersion(), request.version());
        String beforeStatus = hazard.getProcessStatus();
        hazard.submit(request.result(), operator.id());
        hazardRepository.save(hazard);
        OperationLogContext.record("状态", beforeStatus, hazard.getProcessStatus());
        OperationLogContext.record("处理结果", null, request.result());
    }

    /** 复核通过或退回：待复核→已处理/处理中 */
    @Transactional
    @OperationLog(module = "隐患", action = "复核", targetType = "HAZARD", targetIdParam = "id")
    public void recheck(Long id, HazardRecheckRequest request, LoginUser operator) {
        requireManager(operator);
        HazardEntity hazard = requireHazard(id);
        requireNotVoided(hazard);
        VersionGuard.check(hazard.getVersion(), request.version());
        String beforeStatus = hazard.getProcessStatus();
        if (Boolean.TRUE.equals(request.passed())) {
            hazard.passReview(operator.id(), request.result());
            hazardRepository.save(hazard);
            OperationLogContext.append("复核结论 通过");
        } else {
            hazard.rejectReview(operator.id(), request.result());
            hazardRepository.clearSubmitTime(id);
            hazardRepository.save(hazard);
            OperationLogContext.append("复核结论 退回");
        }
        OperationLogContext.record("状态", beforeStatus, hazard.getProcessStatus());
        OperationLogContext.record("复核意见", null, request.result());
    }

    /**
     * 兼容旧三态接口：按当前状态自动路由到直通关闭 / 提交 / 复核通过。
     * 请求体中的 processStatus 字段保留但不再决定流转，避免旧前端调用失败。
     */
    @Transactional
    @OperationLog(module = "隐患", action = "处置", targetType = "HAZARD", targetIdParam = "id")
    public void process(Long id, HazardProcessRequest request, LoginUser operator) {
        HazardEntity hazard = requireHazard(id);
        requireNotVoided(hazard);
        VersionGuard.check(hazard.getVersion(), request.version());
        String beforeStatus = hazard.getProcessStatus();
        String routedAction = switch (beforeStatus) {
            case "待处理" -> {
                requireManager(operator);
                hazard.directClose(request.result(), operator.id());
                yield "直接关闭";
            }
            case "处理中" -> {
                hazard.submit(request.result(), operator.id());
                yield "提交处理";
            }
            case "待复核" -> {
                requireManager(operator);
                hazard.passReview(operator.id(), request.result());
                yield "复核通过";
            }
            default -> throw new BusinessException(409, "隐患已处理，请勿重复处理");
        };
        hazardRepository.save(hazard);
        OperationLogContext.append("路由动作 " + routedAction);
        OperationLogContext.record("状态", beforeStatus, hazard.getProcessStatus());
        OperationLogContext.record("处理结果", null, request.result());
    }

    /** 逻辑作废（P1a）：记录保留证据，列表与统计不再计入；二次作废返回 409 */
    @Transactional
    @OperationLog(module = "隐患", action = "作废", targetType = "HAZARD", targetIdParam = "id")
    public void voidHazard(Long id, VoidRequest request, LoginUser operator) {
        requireManager(operator);
        HazardEntity hazard = requireHazard(id);
        hazard.voidIt(operator.id(), request.reason());
        hazardRepository.save(hazard);
        OperationLogContext.record("状态", null, "已作废");
        OperationLogContext.record("作废原因", null, request.reason());
    }

    private HazardEntity requireHazard(Long id) {
        return hazardRepository.findById(id)
                .orElseThrow(() -> new BusinessException(404, "隐患记录不存在"));
    }

    /** 已作废记录只保留追溯查看，任何流转动作都拒绝（P1a） */
    private void requireNotVoided(HazardEntity hazard) {
        if (hazard.isVoided()) {
            throw new BusinessException(409, "隐患已作废，不可再操作");
        }
    }

    private boolean isManager(LoginUser user) {
        return RoleCodes.ADMIN.equals(user.roleCode()) || RoleCodes.MANAGER.equals(user.roleCode());
    }

    private void requireManager(LoginUser user) {
        if (!isManager(user)) {
            throw new BusinessException(403, "只有管理员可以执行该操作");
        }
    }

    private boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
