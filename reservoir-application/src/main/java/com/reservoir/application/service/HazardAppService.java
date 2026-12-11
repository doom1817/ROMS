package com.reservoir.application.service;

import com.reservoir.api.dto.HazardCreateRequest;
import com.reservoir.api.dto.HazardAssignRequest;
import com.reservoir.api.dto.HazardProcessRequest;
import com.reservoir.api.dto.HazardRecheckRequest;
import com.reservoir.api.dto.HazardSubmitRequest;
import com.reservoir.api.dto.VoidRequest;
import com.reservoir.domain.inspection.adapter.repository.IHazardRepository;
import com.reservoir.domain.inspection.model.entity.HazardEntity;
import com.reservoir.domain.reservoir.adapter.repository.IReservoirRepository;
import com.reservoir.domain.user.adapter.repository.IUserRepository;
import com.reservoir.domain.user.model.entity.SysUserEntity;
import com.reservoir.types.common.PageResult;
import com.reservoir.types.common.RoleCodes;
import com.reservoir.types.context.LoginUser;
import com.reservoir.types.enums.DictEnums;
import com.reservoir.types.exception.BusinessException;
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

    public HazardAppService(IHazardRepository hazardRepository,
                            IReservoirRepository reservoirRepository,
                            FileAppService fileAppService,
                            IUserRepository userRepository) {
        this.hazardRepository = hazardRepository;
        this.reservoirRepository = reservoirRepository;
        this.fileAppService = fileAppService;
        this.userRepository = userRepository;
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
        HazardEntity saved = hazardRepository.save(hazard);
        fileAppService.bind("HAZARD", saved.getId(), request.attachmentIds());
        return saved;
    }

    /** 分派或重新分派：待处理→处理中、处理中→处理中 */
    @Transactional
    public void assign(Long id, HazardAssignRequest request, LoginUser operator) {
        requireManager(operator);
        if (request.priority() != null && !request.priority().isBlank()
                && !ALLOWED_PRIORITIES.contains(request.priority())) {
            throw new BusinessException(400, "内部优先级只允许：一般、紧急");
        }
        HazardEntity hazard = requireHazard(id);
        requireNotVoided(hazard);
        if (request.dueDate().isBefore(LocalDate.now())) {
            throw new BusinessException(400, "办理期限不能早于今天");
        }
        SysUserEntity assignee = userRepository.findById(request.assigneeId())
                .orElseThrow(() -> new BusinessException(400, "责任人不存在"));
        if (assignee.getStatus() == null || assignee.getStatus() != 1) {
            throw new BusinessException(400, "责任人必须是启用用户");
        }
        hazard.assign(request.assigneeId(), request.dueDate(), request.priority());
        hazardRepository.save(hazard);
    }

    /** 责任人提交处理结果：处理中→待复核 */
    @Transactional
    public void submit(Long id, HazardSubmitRequest request, LoginUser operator) {
        HazardEntity hazard = requireHazard(id);
        requireNotVoided(hazard);
        if (!isManager(operator)
                && (hazard.getAssigneeId() == null || !hazard.getAssigneeId().equals(operator.id()))) {
            throw new BusinessException(403, "只有责任人本人或管理员可以提交处理");
        }
        hazard.submit(request.result(), operator.id());
        hazardRepository.save(hazard);
    }

    /** 复核通过或退回：待复核→已处理/处理中 */
    @Transactional
    public void recheck(Long id, HazardRecheckRequest request, LoginUser operator) {
        requireManager(operator);
        HazardEntity hazard = requireHazard(id);
        requireNotVoided(hazard);
        if (Boolean.TRUE.equals(request.passed())) {
            hazard.passReview(operator.id(), request.result());
        } else {
            hazard.rejectReview(operator.id(), request.result());
            hazardRepository.clearSubmitTime(id);
        }
        hazardRepository.save(hazard);
    }

    /**
     * 兼容旧三态接口：按当前状态自动路由到直通关闭 / 提交 / 复核通过。
     * 请求体中的 processStatus 字段保留但不再决定流转，避免旧前端调用失败。
     */
    @Transactional
    public void process(Long id, HazardProcessRequest request, LoginUser operator) {
        HazardEntity hazard = requireHazard(id);
        requireNotVoided(hazard);
        switch (hazard.getProcessStatus()) {
            case "待处理" -> {
                requireManager(operator);
                hazard.directClose(request.result(), operator.id());
            }
            case "处理中" -> hazard.submit(request.result(), operator.id());
            case "待复核" -> {
                requireManager(operator);
                hazard.passReview(operator.id(), request.result());
            }
            default -> throw new BusinessException(409, "隐患已处理，请勿重复处理");
        }
        hazardRepository.save(hazard);
    }

    /** 逻辑作废（P1a）：记录保留证据，列表与统计不再计入；二次作废返回 409 */
    @Transactional
    public void voidHazard(Long id, VoidRequest request, LoginUser operator) {
        requireManager(operator);
        HazardEntity hazard = requireHazard(id);
        hazard.voidIt(operator.id(), request.reason());
        hazardRepository.save(hazard);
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
