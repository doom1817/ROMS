package com.reservoir.apptest.service;

import com.reservoir.api.dto.HazardAssignRequest;
import com.reservoir.api.dto.HazardRecheckRequest;
import com.reservoir.api.dto.HazardSubmitRequest;
import com.reservoir.application.service.FileAppService;
import com.reservoir.application.service.HazardAppService;
import com.reservoir.domain.inspection.adapter.repository.IHazardRepository;
import com.reservoir.domain.inspection.model.entity.HazardEntity;
import com.reservoir.domain.reservoir.adapter.repository.IReservoirRepository;
import com.reservoir.domain.user.adapter.repository.IUserRepository;
import com.reservoir.domain.user.model.entity.SysUserEntity;
import com.reservoir.types.context.LoginUser;
import com.reservoir.types.exception.BusinessException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDate;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 隐患四态闭环单元测试：表 4-1 流转矩阵、权限边界与字段写入。 */
@ExtendWith(MockitoExtension.class)
class HazardServiceImplTest {

    @Mock
    IHazardRepository hazardRepository;
    @Mock
    IReservoirRepository reservoirRepository;
    @Mock
    FileAppService fileAppService;
    @Mock
    IUserRepository userRepository;

    private HazardAppService service;
    private final LoginUser manager = new LoginUser(7L, "mgr", "水库管理员", "MANAGER");
    private final LoginUser inspector = new LoginUser(8L, "insp", "巡检员", "INSPECTOR");

    @BeforeEach
    void setUp() {
        service = new HazardAppService(hazardRepository, reservoirRepository, fileAppService, userRepository);
    }

    private HazardEntity hazard(String status) {
        HazardEntity entity = new HazardEntity();
        entity.setId(1L);
        entity.setReservoirId(1L);
        entity.setReporterId(8L);
        entity.setProcessStatus(status);
        return entity;
    }

    private void given(String status) {
        when(hazardRepository.findById(1L)).thenReturn(Optional.of(hazard(status)));
    }

    private void givenAssignee() {
        SysUserEntity user = new SysUserEntity();
        user.setId(3L);
        user.setStatus(1);
        when(userRepository.findById(3L)).thenReturn(Optional.of(user));
    }

    @Test
    void shouldAssignFromPending() {
        given("待处理");
        givenAssignee();
        service.assign(1L, new HazardAssignRequest(3L, LocalDate.now().plusDays(2), "紧急"), manager);

        HazardEntity saved = capture();
        assertThat(saved.getProcessStatus()).isEqualTo("处理中");
        assertThat(saved.getAssigneeId()).isEqualTo(3L);
        assertThat(saved.getDueDate()).isEqualTo(LocalDate.now().plusDays(2));
        assertThat(saved.getPriority()).isEqualTo("紧急");
        assertThat(saved.getAssignTime()).isNotNull();
    }

    @Test
    void shouldReassignWhileProcessing() {
        given("处理中");
        givenAssignee();
        service.assign(1L, new HazardAssignRequest(3L, LocalDate.now().plusDays(5), null), manager);

        HazardEntity saved = capture();
        assertThat(saved.getProcessStatus()).isEqualTo("处理中");
        assertThat(saved.getAssigneeId()).isEqualTo(3L);
        assertThat(saved.getDueDate()).isEqualTo(LocalDate.now().plusDays(5));
    }

    @Test
    void shouldSubmitToPendingReview() {
        given("处理中");
        service.submit(1L, new HazardSubmitRequest("已加固"), manager);

        HazardEntity saved = capture();
        assertThat(saved.getProcessStatus()).isEqualTo("待复核");
        assertThat(saved.getHandlerId()).isEqualTo(7L);
        assertThat(saved.getHandleResult()).isEqualTo("已加固");
        assertThat(saved.getSubmitTime()).isNotNull();
    }

    @Test
    void shouldPassReviewToProcessed() {
        given("待复核");
        service.recheck(1L, new HazardRecheckRequest(true, "复核通过"), manager);

        HazardEntity saved = capture();
        assertThat(saved.getProcessStatus()).isEqualTo("已处理");
        assertThat(saved.getRecheckPassed()).isTrue();
        assertThat(saved.getRecheckId()).isEqualTo(7L);
        assertThat(saved.getHandleTime()).isNotNull();
    }

    @Test
    void shouldRejectReviewBackToProcessing() {
        given("待复核");
        service.recheck(1L, new HazardRecheckRequest(false, "照片不清晰，重新处理"), manager);

        HazardEntity saved = capture();
        assertThat(saved.getProcessStatus()).isEqualTo("处理中");
        assertThat(saved.getRecheckPassed()).isFalse();
        assertThat(saved.getSubmitTime()).isNull();
        assertThat(saved.getRecheckResult()).contains("重新处理");
    }

    @Test
    void shouldDirectCloseFromPendingWithCloseType() {
        given("待处理");
        service.process(1L, new com.reservoir.api.dto.HazardProcessRequest("已处理", "误报"), manager);

        HazardEntity saved = capture();
        assertThat(saved.getProcessStatus()).isEqualTo("已处理");
        assertThat(saved.getCloseType()).isEqualTo("direct");
        assertThat(saved.getHandleTime()).isNotNull();
    }

    @Test
    void shouldReturn409ForAnyActionOnProcessed() {
        given("已处理");
        assertThatThrownBy(() -> service.submit(1L, new HazardSubmitRequest("再次处理"), manager))
                .isInstanceOf(BusinessException.class).extracting("code").isEqualTo(409);
        assertThatThrownBy(() -> service.recheck(1L, new HazardRecheckRequest(true, "再复核"), manager))
                .isInstanceOf(BusinessException.class).extracting("code").isEqualTo(409);
        verify(hazardRepository, never()).save(any());
    }

    @Test
    void shouldRejectIllegalTransitionFromPending() {
        given("待处理");
        assertThatThrownBy(() -> service.submit(1L, new HazardSubmitRequest("直接提交"), manager))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("当前状态不能提交处理")
                .extracting("code").isEqualTo(409);
        verify(hazardRepository, never()).save(any());
    }

    @Test
    void shouldValidateAssigneeAndDueDate() {
        given("待处理");
        assertThatThrownBy(() -> service.assign(1L,
                new HazardAssignRequest(3L, LocalDate.now().minusDays(1), null), manager))
                .isInstanceOf(BusinessException.class).hasMessage("办理期限不能早于今天");

        SysUserEntity disabled = new SysUserEntity();
        disabled.setId(3L);
        disabled.setStatus(0);
        when(userRepository.findById(3L)).thenReturn(Optional.of(disabled));
        assertThatThrownBy(() -> service.assign(1L,
                new HazardAssignRequest(3L, LocalDate.now().plusDays(1), null), manager))
                .isInstanceOf(BusinessException.class).hasMessage("责任人必须是启用用户");
    }

    @Test
    void shouldEnforceRoleBoundaries() {
        // 权限检查发生在查询记录之前，因此无需 stub findById
        assertThatThrownBy(() -> service.assign(1L,
                new HazardAssignRequest(3L, LocalDate.now().plusDays(1), null), inspector))
                .isInstanceOf(BusinessException.class).extracting("code").isEqualTo(403);
        assertThatThrownBy(() -> service.recheck(1L, new HazardRecheckRequest(true, "通过"), inspector))
                .isInstanceOf(BusinessException.class).extracting("code").isEqualTo(403);
    }

    @Test
    void shouldAllowOnlyAssigneeOrManagerToSubmit() {
        HazardEntity assigned = hazard("处理中");
        assigned.setAssigneeId(3L);
        when(hazardRepository.findById(1L)).thenReturn(Optional.of(assigned));

        assertThatThrownBy(() -> service.submit(1L, new HazardSubmitRequest("别人提交"), inspector))
                .isInstanceOf(BusinessException.class).extracting("code").isEqualTo(403);

        service.submit(1L, new HazardSubmitRequest("本人提交"), new LoginUser(3L, "owner", "责任人", "INSPECTOR"));
        assertThat(capture().getProcessStatus()).isEqualTo("待复核");
    }

    @Test
    void shouldRejectUnknownPriorityOnAssign() {
        // 优先级校验先于记录查询与责任人查询，因此不 stub 仓储
        assertThatThrownBy(() -> service.assign(1L,
                new HazardAssignRequest(3L, LocalDate.now().plusDays(1), "加急"), manager))
                .isInstanceOf(BusinessException.class)
                .hasMessage("内部优先级只允许：一般、紧急");
        verify(hazardRepository, never()).save(any());
    }

    @Test
    void shouldRequireResultOnPassReview() {
        given("待复核");
        assertThatThrownBy(() -> service.recheck(1L, new HazardRecheckRequest(true, "  "), manager))
                .isInstanceOf(BusinessException.class)
                .hasMessage("处理结果不能为空");
        verify(hazardRepository, never()).save(any());
    }

    private HazardEntity capture() {
        ArgumentCaptor<HazardEntity> captor = ArgumentCaptor.forClass(HazardEntity.class);
        verify(hazardRepository).save(captor.capture());
        return captor.getValue();
    }
}
