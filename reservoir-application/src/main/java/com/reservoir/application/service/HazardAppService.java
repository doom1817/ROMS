package com.reservoir.application.service;

import com.reservoir.api.dto.HazardCreateRequest;
import com.reservoir.api.dto.HazardProcessRequest;
import com.reservoir.domain.inspection.adapter.repository.IHazardRepository;
import com.reservoir.domain.inspection.model.entity.HazardEntity;
import com.reservoir.domain.reservoir.adapter.repository.IReservoirRepository;
import com.reservoir.types.common.PageResult;
import com.reservoir.types.common.RoleCodes;
import com.reservoir.types.context.LoginUser;
import com.reservoir.types.enums.DictEnums;
import com.reservoir.types.exception.BusinessException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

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

    private final IHazardRepository hazardRepository;
    private final IReservoirRepository reservoirRepository;
    private final FileAppService fileAppService;

    public HazardAppService(IHazardRepository hazardRepository,
                            IReservoirRepository reservoirRepository,
                            FileAppService fileAppService) {
        this.hazardRepository = hazardRepository;
        this.reservoirRepository = reservoirRepository;
        this.fileAppService = fileAppService;
    }

    public PageResult<HazardEntity> page(Long reservoirId, String hazardLevel, String processStatus,
                                         long current, long size, LoginUser viewer) {
        if (reservoirId != null && reservoirRepository.findById(reservoirId).isEmpty()) {
            throw new BusinessException(404, "水库不存在");
        }
        boolean inspectorScope = RoleCodes.INSPECTOR.equals(viewer.roleCode());
        int offset = (int) Math.max(0, (current - 1) * size);
        List<HazardEntity> records = hazardRepository.findPage(
                reservoirId, hazardLevel, processStatus, viewer.id(), inspectorScope, offset, (int) size);
        long total = hazardRepository.countPage(
                reservoirId, hazardLevel, processStatus, viewer.id(), inspectorScope);
        return new PageResult<>(records, total, current, size);
    }

    public HazardEntity detail(Long id, LoginUser viewer) {
        HazardEntity hazard = hazardRepository.findById(id)
                .orElseThrow(() -> new BusinessException(404, "隐患记录不存在"));
        if (RoleCodes.INSPECTOR.equals(viewer.roleCode())
                && !viewer.id().equals(hazard.getReporterId())) {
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
                null);
        HazardEntity saved = hazardRepository.save(hazard);
        fileAppService.bind("HAZARD", saved.getId(), request.attachmentIds());
        return saved;
    }

    /**
     * 兼容旧三态接口的处置入口：目标状态只允许"处理中/已处理"，不填默认"已处理"。
     * 四态流程（分派/提交/复核）在 P1 阶段以独立接口实现，届时本方法保留做兼容路由。
     */
    @Transactional
    public void process(Long id, HazardProcessRequest request, LoginUser handler) {
        HazardEntity hazard = hazardRepository.findById(id)
                .orElseThrow(() -> new BusinessException(404, "隐患记录不存在"));
        if (STATUS_PROCESSED.equals(hazard.getProcessStatus())) {
            throw new BusinessException(409, "隐患已处理，请勿重复处理");
        }
        String target = isBlank(request.processStatus()) ? STATUS_PROCESSED : request.processStatus();
        if (!STATUS_PROCESSING.equals(target) && !STATUS_PROCESSED.equals(target)) {
            throw new BusinessException(400, "处理状态只允许：处理中、已处理");
        }
        hazard.transitTo(target, handler.id(), request.result());
        hazardRepository.save(hazard);
    }

    private boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
