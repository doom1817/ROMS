package com.reservoir.apptest.service;

import com.reservoir.api.dto.AiAnswerResponse;
import com.reservoir.application.config.AiProperties;
import com.reservoir.domain.ai.adapter.gateway.ChatCompletionGateway;
import com.reservoir.application.service.AiAppService;
import com.reservoir.application.service.AiFunctionExecutor;
import com.reservoir.domain.ai.adapter.repository.IAiReportRepository;
import com.reservoir.domain.inspection.adapter.repository.IHazardRepository;
import com.reservoir.domain.monitor.adapter.repository.IMonitorDataRepository;
import com.reservoir.domain.monitor.adapter.repository.IWarningRepository;
import com.reservoir.domain.monitor.model.entity.MonitorDataEntity;
import com.reservoir.domain.reservoir.adapter.repository.IReservoirRepository;
import com.reservoir.domain.reservoir.model.entity.ReservoirEntity;
import com.reservoir.types.context.LoginUser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.lenient;

/**
 * function calling 循环测试：用可编排的桩网关模拟模型的"要函数 → 给答案"行为，
 * 验证取数回灌、防幻觉拦截、轮次上限与降级都在离线环境下可被断言。
 *
 * @author kdoom
 */
@ExtendWith(MockitoExtension.class)
class AiFunctionCallingLoopTest {

    @Mock
    IAiReportRepository reportRepository;
    @Mock
    IReservoirRepository reservoirRepository;
    @Mock
    IMonitorDataRepository monitorRepository;
    @Mock
    IWarningRepository warningRepository;
    @Mock
    IHazardRepository hazardRepository;
    @Mock
    com.reservoir.application.service.TrendAppService trendAppService;

    /** 按调用次序依次返回预置的模型回复；用完后重复最后一条 */
    private static final class StubGateway implements ChatCompletionGateway {
        final List<Map<String, Object>> replies = new ArrayList<>();
        final List<List<Map<String, Object>>> received = new ArrayList<>();
        int index = 0;

        @Override
        public Map<String, Object> complete(List<Map<String, Object>> messages, Map<String, Object> tools) {
            received.add(new ArrayList<>(messages));
            if (replies.isEmpty()) {
                return null;
            }
            Map<String, Object> reply = replies.get(Math.min(index, replies.size() - 1));
            index++;
            return reply;
        }
    }

    private StubGateway gateway;
    private AiAppService service;
    private final ReservoirEntity reservoir = new ReservoirEntity();
    private final LoginUser manager = new LoginUser(2L, "manager", "管理员", "MANAGER");

    @BeforeEach
    void setUp() {
        gateway = new StubGateway();
        AiProperties properties = new AiProperties();
        properties.setEnabled(true);
        properties.setApiKey("test-key");
        properties.setModel("test-model");
        properties.setTimeout(Duration.ofSeconds(2));
        AiFunctionExecutor executor = new AiFunctionExecutor(reservoirRepository, monitorRepository,
                warningRepository, hazardRepository, trendAppService);
        service = new AiAppService(properties, reportRepository, reservoirRepository,
                monitorRepository, warningRepository, executor, gateway);

        reservoir.setId(1L);
        reservoir.setReservoirName("循环测试水库");
        lenient().when(reservoirRepository.findById(1L)).thenReturn(Optional.of(reservoir));

        MonitorDataEntity m = new MonitorDataEntity();
        m.setMonitorTime(LocalDateTime.of(2026, 12, 12, 8, 0));
        m.setWaterLevel(new BigDecimal("23.80"));
        m.setRainfall(new BigDecimal("2.5"));
        lenient().when(monitorRepository.findPage(eq(1L), isNull(), isNull(), anyInt(), anyInt()))
                .thenReturn(List.of(m));
        lenient().when(warningRepository.countPage(any(), any(), any(), any(), any())).thenReturn(0L);
        lenient().when(hazardRepository.countPage(any(), any(), any(), any(), anyBoolean(), any(), anyBoolean()))
                .thenReturn(0L);
    }

    /** 构造一个 tool_calls 回复 */
    private Map<String, Object> toolCallReply(String functionName, String arguments) {
        Map<String, Object> call = new LinkedHashMap<>();
        call.put("id", "call_" + functionName);
        call.put("type", "function");
        call.put("function", Map.of("name", functionName, "arguments", arguments));
        Map<String, Object> message = new LinkedHashMap<>();
        message.put("role", "assistant");
        message.put("tool_calls", List.of(call));
        return message;
    }

    private Map<String, Object> textReply(String content) {
        Map<String, Object> message = new LinkedHashMap<>();
        message.put("role", "assistant");
        message.put("content", content);
        return message;
    }

    @Test
    void shouldCallFunctionThenAnswerWithSupportedNumbers() {
        gateway.replies.add(toolCallReply("get_reservoir_overview", "{}"));
        gateway.replies.add(textReply("当前水位 23.80 米，暂无未处理预警。"));

        AiAnswerResponse answer = service.answer("现在水位多少？", 1L, manager);

        assertThat(answer.answer()).contains("23.80");
        assertThat(answer.calledFunctions()).containsExactly("get_reservoir_overview");
        assertThat(answer.degradedReason()).isNull();
        // 第二轮请求必须把 assistant(tool_calls) 与 tool 结果都带上，否则模型拿不到数据
        List<Map<String, Object>> secondRound = gateway.received.get(1);
        assertThat(secondRound).anyMatch(m -> "tool".equals(m.get("role")));
        assertThat(secondRound).anyMatch(m -> m.containsKey("tool_calls"));
    }

    @Test
    void shouldAllowNumbersUserMentionedInQuestion() {
        gateway.replies.add(toolCallReply("get_recent_monitor_data", "{\"limit\":20}"));
        // 模型复述问句里的 50，它不是数据结论而是用户自己的输入
        gateway.replies.add(textReply("您请求了 50 条，系统单次最多返回 20 条，已在下方列出。"));

        AiAnswerResponse answer = service.answer("最近 50 条监测数据有哪些？", 1L, manager);

        assertThat(answer.degradedReason()).isNull();
        assertThat(answer.answer()).contains("50").contains("20");
    }

    @Test
    void shouldBlockAnswerWithInventedNumber() {
        gateway.replies.add(toolCallReply("get_reservoir_overview", "{}"));
        // 24.5 在事实里不存在
        gateway.replies.add(textReply("当前水位 24.5 米，已接近汛限。"));

        AiAnswerResponse answer = service.answer("现在水位多少？", 1L, manager);

        assertThat(answer.answer()).contains("未能核对").contains("24.5");
        assertThat(answer.answer()).doesNotContain("已接近汛限");
        assertThat(answer.degradedReason()).isEqualTo("答案数值无数据支撑");
    }

    @Test
    void shouldBlockNumberWhenModelSkipsDataFunction() {
        // 模型直接给数值，一个函数都没调
        gateway.replies.add(textReply("当前水位 23.80 米。"));

        AiAnswerResponse answer = service.answer("现在水位多少？", 1L, manager);

        assertThat(answer.degradedReason()).isEqualTo("答案数值无数据支撑");
        assertThat(answer.calledFunctions()).isEmpty();
    }

    @Test
    void shouldFallbackWhenModelUnavailable() {
        // replies 为空，桩网关返回 null
        AiAnswerResponse answer = service.answer("现在水位多少？", 1L, manager);

        assertThat(answer.answer()).contains("未配置AI服务");
        assertThat(answer.degradedReason()).isEqualTo("模型调用失败");
    }

    @Test
    void shouldStopAfterMaxRounds() {
        // 模型一直要函数，永不收尾
        gateway.replies.add(toolCallReply("get_reservoir_overview", "{}"));

        AiAnswerResponse answer = service.answer("现在水位多少？", 1L, manager);

        assertThat(answer.degradedReason()).isEqualTo("函数调用轮次超限");
        // 4 轮上限，不能无限循环
        assertThat(gateway.index).isEqualTo(4);
    }

    @Test
    void shouldSurviveSingleFunctionFailure() {
        // analysisHours 非法页会被夹紧，但未知函数名会让执行器抛错，此处验证不中断整轮
        gateway.replies.add(toolCallReply("delete_everything", "{}"));
        gateway.replies.add(textReply("当前未查到相关数据。"));

        AiAnswerResponse answer = service.answer("随便问问", 1L, manager);

        // 失败函数不计入来源，但模型仍能给出文字回答
        assertThat(answer.calledFunctions()).isEmpty();
        assertThat(answer.answer()).contains("未查到");
        assertThat(answer.degradedReason()).isNull();
    }

    @Test
    void shouldHandleMultipleToolCallsInOneRound() {
        Map<String, Object> call1 = new LinkedHashMap<>();
        call1.put("id", "c1");
        call1.put("function", Map.of("name", "get_reservoir_overview", "arguments", "{}"));
        Map<String, Object> call2 = new LinkedHashMap<>();
        call2.put("id", "c2");
        call2.put("function", Map.of("name", "get_recent_monitor_data", "arguments", "{\"limit\":3}"));
        Map<String, Object> message = new LinkedHashMap<>();
        message.put("role", "assistant");
        message.put("tool_calls", List.of(call1, call2));
        gateway.replies.add(message);
        gateway.replies.add(textReply("最新水位 23.80 米。"));

        AiAnswerResponse answer = service.answer("水位和最近数据？", 1L, manager);

        assertThat(answer.calledFunctions())
                .containsExactly("get_reservoir_overview", "get_recent_monitor_data");
        assertThat(answer.answer()).contains("23.80");
    }

    @Test
    void shouldNotCallModelWhenAiDisabled() {
        AiProperties disabled = new AiProperties();
        disabled.setEnabled(false);
        AiFunctionExecutor executor = new AiFunctionExecutor(reservoirRepository, monitorRepository,
                warningRepository, hazardRepository, trendAppService);
        AiAppService offService = new AiAppService(disabled, reportRepository, reservoirRepository,
                monitorRepository, warningRepository, executor, gateway);

        AiAnswerResponse answer = offService.answer("现在水位多少？", 1L, manager);

        assertThat(answer.degradedReason()).isEqualTo("未配置AI服务");
        // 未启用时一次外部请求都不发
        assertThat(gateway.index).isZero();
    }
}
