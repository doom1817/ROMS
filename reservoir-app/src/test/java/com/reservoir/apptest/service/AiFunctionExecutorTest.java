package com.reservoir.apptest.service;

import com.reservoir.application.service.AiFunctionExecutor;
import com.reservoir.application.service.TrendAppService;
import com.reservoir.domain.ai.service.AnswerGrounding;
import com.reservoir.domain.inspection.adapter.repository.IHazardRepository;
import com.reservoir.domain.inspection.model.entity.HazardEntity;
import com.reservoir.domain.monitor.adapter.repository.IMonitorDataRepository;
import com.reservoir.domain.monitor.adapter.repository.IWarningRepository;
import com.reservoir.domain.monitor.model.entity.MonitorDataEntity;
import com.reservoir.domain.monitor.model.entity.WarningEntity;
import com.reservoir.domain.monitor.model.valobj.TrendHintVO;
import com.reservoir.domain.reservoir.adapter.repository.IReservoirRepository;
import com.reservoir.domain.reservoir.model.entity.ReservoirEntity;
import com.reservoir.types.context.LoginUser;
import com.reservoir.types.exception.BusinessException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.verify;

/**
 * 数据函数执行器单测：水库锁定、数据范围裁剪、参数夹紧与未知函数拒绝。
 *
 * @author kdoom
 */
@ExtendWith(MockitoExtension.class)
class AiFunctionExecutorTest {

    @Mock
    IReservoirRepository reservoirRepository;
    @Mock
    IMonitorDataRepository monitorRepository;
    @Mock
    IWarningRepository warningRepository;
    @Mock
    IHazardRepository hazardRepository;
    @Mock
    TrendAppService trendAppService;

    private AiFunctionExecutor executor;
    private final ReservoirEntity reservoir = new ReservoirEntity();
    private final LoginUser inspector = new LoginUser(7L, "inspector", "巡查员", "INSPECTOR");
    private final LoginUser manager = new LoginUser(2L, "manager", "管理员", "MANAGER");

    @BeforeEach
    void setUp() {
        executor = new AiFunctionExecutor(reservoirRepository, monitorRepository,
                warningRepository, hazardRepository, trendAppService);
        reservoir.setId(1L);
        reservoir.setReservoirName("函数测试水库");
        reservoir.setNormalWaterLevel(new BigDecimal("24.00"));
        reservoir.setWarningWaterLevel(new BigDecimal("23.50"));
        lenient().when(reservoirRepository.findById(1L)).thenReturn(Optional.of(reservoir));
    }

    @Test
    void shouldRejectUnknownFunction() {
        assertThatThrownBy(() -> executor.execute("delete_all_data", 1L, manager, Map.of()))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("不支持的数据函数");
    }

    @Test
    void shouldRejectUnknownReservoir() {
        assertThatThrownBy(() -> executor.execute("get_reservoir_overview", 999999L, manager, Map.of()))
                .isInstanceOf(BusinessException.class)
                .hasMessage("水库不存在");
    }

    @Test
    @SuppressWarnings("unchecked")
    void shouldReturnOverviewWithLatestMonitor() {
        MonitorDataEntity m = new MonitorDataEntity();
        m.setMonitorTime(LocalDateTime.of(2026, 12, 12, 8, 0));
        m.setWaterLevel(new BigDecimal("23.80"));
        m.setRainfall(new BigDecimal("2.5"));
        lenient().when(monitorRepository.findPage(eq(1L), isNull(), isNull(), eq(0), eq(1)))
                .thenReturn(List.of(m));
        lenient().when(warningRepository.countPage(any(), any(), any(), any(), any())).thenReturn(3L);
        lenient().when(hazardRepository.countPage(any(), any(), any(), any(), anyBoolean(), any(), anyBoolean()))
                .thenReturn(2L);

        Map<String, Object> fact = (Map<String, Object>) executor.execute(
                "get_reservoir_overview", 1L, manager, Map.of());

        assertThat(fact.get("水库名称")).isEqualTo("函数测试水库");
        assertThat(fact.get("未处理预警数")).isEqualTo(3L);
        assertThat(fact.get("未闭环隐患数")).isEqualTo(2L);
        Map<String, Object> latest = (Map<String, Object>) fact.get("最新监测");
        assertThat(latest.get("水位")).isEqualTo(new BigDecimal("23.80"));
    }

    @Test
    void shouldScopeHazardsToInspectorOwnRecords() {
        lenient().when(hazardRepository.findPage(any(), any(), any(), any(), anyBoolean(), any(), anyBoolean(),
                anyInt(), anyInt())).thenReturn(List.of(new HazardEntity()));

        executor.execute("get_open_hazards", 1L, inspector, Map.of());

        ArgumentCaptor<Long> viewerId = ArgumentCaptor.forClass(Long.class);
        ArgumentCaptor<Boolean> scope = ArgumentCaptor.forClass(Boolean.class);
        verify(hazardRepository).findPage(eq(1L), any(), any(), viewerId.capture(),
                scope.capture(), any(), anyBoolean(), anyInt(), anyInt());
        // INSPECTOR 必须带本人 id 且开启范围过滤，否则问答会泄露他人的隐患
        assertThat(viewerId.getValue()).isEqualTo(7L);
        assertThat(scope.getValue()).isTrue();
    }

    @Test
    void shouldNotScopeHazardsForManager() {
        lenient().when(hazardRepository.findPage(any(), any(), any(), any(), anyBoolean(), any(), anyBoolean(),
                anyInt(), anyInt())).thenReturn(List.of(new HazardEntity()));

        executor.execute("get_open_hazards", 1L, manager, Map.of());

        ArgumentCaptor<Boolean> scope = ArgumentCaptor.forClass(Boolean.class);
        // 隐患 findPage 第 5 个参数是基本类型 boolean，匹配器也要用 anyBoolean
        verify(hazardRepository).findPage(eq(1L), any(), any(), any(), scope.capture(),
                any(), anyBoolean(), anyInt(), anyInt());
        assertThat(scope.getValue()).isFalse();
    }

    @Test
    @SuppressWarnings("unchecked")
    void shouldClampLimitArgument() {
        lenient().when(monitorRepository.findPage(any(), any(), any(), anyInt(), anyInt()))
                .thenReturn(List.of());

        // 模型给出离谱参数时夹到 1-20，而不是让查询返回上千行
        executor.execute("get_recent_monitor_data", 1L, manager, Map.of("limit", 9999));
        verify(monitorRepository).findPage(eq(1L), isNull(), isNull(), eq(0), eq(20));

        executor.execute("get_recent_monitor_data", 1L, manager, Map.of("limit", 0));
        verify(monitorRepository).findPage(eq(1L), isNull(), isNull(), eq(0), eq(1));
    }

    @Test
    void shouldAcceptStringArgument() {
        lenient().when(monitorRepository.findPage(any(), any(), any(), anyInt(), anyInt()))
                .thenReturn(List.of());
        // 有些模型把数字写成字符串
        executor.execute("get_recent_monitor_data", 1L, manager, Map.of("limit", "5"));
        verify(monitorRepository).findPage(eq(1L), isNull(), isNull(), eq(0), eq(5));
    }

    @Test
    @SuppressWarnings("unchecked")
    void shouldClampTrendHoursAndReturnUnavailableReason() {
        lenient().when(trendAppService.estimate(eq(1L), any(), any()))
                .thenReturn(TrendHintVO.unavailable("NO_DATA", "样本不足"));

        Map<String, Object> fact = (Map<String, Object>) executor.execute(
                "get_trend_hint", 1L, manager, Map.of("analysisHours", 10000));

        // 超范围参数被夹到 168 而不是抛 400 让整轮问答失败
        verify(trendAppService).estimate(eq(1L), eq(168), any());
        assertThat(fact.get("可估算")).isEqualTo(false);
        assertThat(fact.get("原因")).isEqualTo("样本不足");
    }

    @Test
    @SuppressWarnings("unchecked")
    void shouldFlagTruncationWhenRequestExceedsCap() {
        lenient().when(monitorRepository.findPage(any(), any(), any(), anyInt(), anyInt()))
                .thenReturn(List.of());
        // 模型要 50 条，实际只能给 20 条，必须如实标记被截断
        Map<String, Object> fact = (Map<String, Object>) executor.execute(
                "get_recent_monitor_data", 1L, manager, Map.of("limit", 50));
        assertThat(fact.get("请求条数")).isEqualTo(20);
        // 说明是给模型看的结论句，要写死"未返回"，不能只给布尔值
        assertThat((String) fact.get("说明")).contains("未全部返回").contains("一部分");

        // 要 5 条则不截断
        Map<String, Object> small = (Map<String, Object>) executor.execute(
                "get_recent_monitor_data", 1L, manager, Map.of("limit", 5));
        assertThat((String) small.get("说明")).contains("全部返回");
    }

    @Test
    @SuppressWarnings("unchecked")
    void shouldGroupWarningsByTypeSoModelNeedNotCount() {
        WarningEntity a = new WarningEntity();
        a.setWarningType("水位预警");
        WarningEntity b = new WarningEntity();
        b.setWarningType("水位预警");
        WarningEntity c = new WarningEntity();
        c.setWarningType("雨量预警");
        lenient().when(warningRepository.findPage(any(), any(), any(), any(), any(), anyInt(), anyInt()))
                .thenReturn(List.of(a, b, c));
        lenient().when(warningRepository.countPage(any(), any(), any(), any(), any())).thenReturn(3L);

        Map<String, Object> fact = (Map<String, Object>) executor.execute(
                "get_active_warnings", 1L, manager, Map.of());

        Map<String, Long> byType = (Map<String, Long>) fact.get("按类型统计");
        assertThat(byType).containsEntry("水位预警", 2L).containsEntry("雨量预警", 1L);
        // 分组计数要能被防幻觉校验认可，否则模型照样算编造
        assertThat(AnswerGrounding.findUnsupportedNumbers("水位 2 条，雨量 1 条",
                AnswerGrounding.collectFacts(fact), true)).isEmpty();
    }

    @Test
    @SuppressWarnings("unchecked")
    void shouldGroupHazardsByLevelAndStatus() {
        HazardEntity h1 = new HazardEntity();
        h1.setHazardLevel("一般");
        h1.setProcessStatus("待处理");
        HazardEntity h2 = new HazardEntity();
        h2.setHazardLevel("较大");
        h2.setProcessStatus("待处理");
        lenient().when(hazardRepository.findPage(any(), any(), any(), any(), anyBoolean(), any(), anyBoolean(),
                anyInt(), anyInt())).thenReturn(List.of(h1, h2));
        lenient().when(hazardRepository.countPage(any(), any(), any(), any(), anyBoolean(), any(), anyBoolean()))
                .thenReturn(2L);

        Map<String, Object> fact = (Map<String, Object>) executor.execute(
                "get_open_hazards", 1L, manager, Map.of());

        assertThat((Map<String, Long>) fact.get("按等级统计")).containsEntry("一般", 1L).containsEntry("较大", 1L);
        assertThat((Map<String, Long>) fact.get("按状态统计")).containsEntry("待处理", 2L);
    }

    @Test
    @SuppressWarnings("unchecked")
    void shouldReportWarningTotalWhenTruncated() {
        WarningEntity w = new WarningEntity();
        w.setWarningType("水位");
        lenient().when(warningRepository.findPage(any(), any(), any(), any(), any(), anyInt(), anyInt()))
                .thenReturn(List.of(w));
        // 库里未处理 42 条，只列出 1 条，回答要能说出总数
        lenient().when(warningRepository.countPage(any(), any(), any(), any(), any())).thenReturn(42L);

        Map<String, Object> fact = (Map<String, Object>) executor.execute(
                "get_active_warnings", 1L, manager, Map.of("limit", 1));
        assertThat(fact.get("条数")).isEqualTo(1);
        assertThat(fact.get("未处理总数")).isEqualTo(42L);
        assertThat(fact.get("已截断")).isEqualTo(true);
    }

    @Test
    @SuppressWarnings("unchecked")
    void shouldReportHazardTotalWhenTruncated() {
        lenient().when(hazardRepository.findPage(any(), any(), any(), any(), anyBoolean(), any(), anyBoolean(),
                anyInt(), anyInt())).thenReturn(List.of(new HazardEntity()));
        lenient().when(hazardRepository.countPage(any(), any(), any(), any(), anyBoolean(), any(), anyBoolean()))
                .thenReturn(9L);

        Map<String, Object> fact = (Map<String, Object>) executor.execute(
                "get_open_hazards", 1L, manager, Map.of("limit", 1));
        assertThat(fact.get("条数")).isEqualTo(1);
        assertThat(fact.get("未闭环总数")).isEqualTo(9L);
        assertThat(fact.get("已截断")).isEqualTo(true);
    }

    @Test
    @SuppressWarnings("unchecked")
    void shouldReturnEmptyWarningListWhenNone() {
        lenient().when(warningRepository.findPage(any(), any(), any(), any(), any(), anyInt(), anyInt()))
                .thenReturn(List.of());
        Map<String, Object> fact = (Map<String, Object>) executor.execute(
                "get_active_warnings", 1L, manager, Map.of());
        assertThat(fact.get("条数")).isEqualTo(0);
        assertThat((List<Object>) fact.get("数据")).isEmpty();
    }

    @Test
    @SuppressWarnings("unchecked")
    void shouldMapWarningFields() {
        WarningEntity w = new WarningEntity();
        w.setWarningType("水位");
        w.setWarningLevel("严重");
        w.setWarningValue(new BigDecimal("24.10"));
        w.setWarningThreshold(new BigDecimal("23.50"));
        w.setWarningContent("超汛限");
        lenient().when(warningRepository.findPage(any(), any(), any(), any(), any(), anyInt(), anyInt()))
                .thenReturn(List.of(w));

        Map<String, Object> fact = (Map<String, Object>) executor.execute(
                "get_active_warnings", 1L, manager, Map.of());
        List<Map<String, Object>> rows = (List<Map<String, Object>>) fact.get("数据");
        assertThat(rows).hasSize(1);
        assertThat(rows.get(0).get("预警值")).isEqualTo(new BigDecimal("24.10"));
        assertThat(rows.get(0).get("阈值")).isEqualTo(new BigDecimal("23.50"));
    }
}
