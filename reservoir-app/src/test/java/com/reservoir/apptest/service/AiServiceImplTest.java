package com.reservoir.apptest.service;

import com.reservoir.application.config.AiProperties;
import com.reservoir.application.service.AiAppService;
import com.reservoir.domain.ai.adapter.repository.IAiReportRepository;
import com.reservoir.domain.ai.model.entity.AiReportEntity;
import com.reservoir.domain.monitor.adapter.repository.IMonitorDataRepository;
import com.reservoir.domain.monitor.adapter.repository.IWarningRepository;
import com.reservoir.domain.monitor.model.entity.MonitorDataEntity;
import com.reservoir.domain.monitor.model.entity.WarningEntity;
import com.reservoir.domain.reservoir.adapter.repository.IReservoirRepository;
import com.reservoir.domain.reservoir.model.entity.ReservoirEntity;
import com.reservoir.types.exception.BusinessException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Duration;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.verify;

/**
 * AI 降级单元测试：未配置 Key、配置了 Key 但网络不可达（连接被拒）
 * 时都稳定降级为本地报告，异常信息不外泄；资源与类型校验。
 */
@ExtendWith(MockitoExtension.class)
class AiServiceImplTest {

    @Mock
    IAiReportRepository reportRepository;
    @Mock
    IReservoirRepository reservoirRepository;
    @Mock
    IMonitorDataRepository monitorRepository;
    @Mock
    IWarningRepository warningRepository;

    private AiProperties properties;
    private AiAppService service;
    private final ReservoirEntity reservoir = new ReservoirEntity();

    @BeforeEach
    void setUp() {
        properties = new AiProperties();
        properties.setEnabled(false);
        properties.setTimeout(Duration.ofSeconds(2));
        service = new AiAppService(properties, reportRepository, reservoirRepository,
                monitorRepository, warningRepository);
        reservoir.setId(1L);
        reservoir.setReservoirName("降级测试水库");
    }

    private void stubContextData() {
        lenient().when(reservoirRepository.findById(1L)).thenReturn(Optional.of(reservoir));
        lenient().when(monitorRepository.findPage(any(), any(), any(), anyInt(), anyInt()))
                .thenReturn(List.of(new MonitorDataEntity()));
        lenient().when(warningRepository.findPage(any(), any(), any(), any(), any(),
                anyInt(), anyInt())).thenReturn(List.of(new WarningEntity()));
        lenient().when(reportRepository.save(any(AiReportEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
    }

    @Test
    void shouldFallBackToLocalReportWhenKeyMissing() {
        stubContextData();
        AiReportEntity report = service.generate(1L, "日报", 9L);
        assertThat(report.getReportContent()).contains("运行概况").contains("风险提示");
        assertThat(report.getGeneratedBy()).isEqualTo(9L);
        verify(reportRepository).save(any(AiReportEntity.class));
    }

    @Test
    void shouldFallBackToLocalReportWhenEndpointUnreachable() {
        // 配置了 Key 但指向本机未监听端口：连接立即被拒，应降级为本地报告且不抛异常
        properties.setEnabled(true);
        properties.setApiKey("test-key-not-a-secret");
        properties.setBaseUrl("http://127.0.0.1:1");
        service = new AiAppService(properties, reportRepository, reservoirRepository,
                monitorRepository, warningRepository);
        stubContextData();
        AiReportEntity report = service.generate(1L, "日报", 9L);
        assertThat(report.getReportContent()).contains("运行概况");
        assertThat(report.getReportContent()).doesNotContain("test-key-not-a-secret");
        verify(reportRepository).save(any(AiReportEntity.class));
    }

    @Test
    void shouldRejectUnknownReservoirAndReportType() {
        stubContextData();
        assertThatThrownBy(() -> service.generate(999999L, "日报", 9L))
                .isInstanceOf(BusinessException.class)
                .hasMessage("水库不存在")
                .extracting("code")
                .isEqualTo(404);
        assertThatThrownBy(() -> service.generate(1L, "年报", 9L))
                .isInstanceOf(BusinessException.class)
                .hasMessage("报告类型只允许：日报、周报、月报")
                .extracting("code")
                .isEqualTo(400);
    }

    @Test
    void shouldAnswerWithFallbackAndRejectUnknownReservoir() {
        stubContextData();
        assertThat(service.answer("水位如何？", 1L)).contains("建议先查看");
        assertThatThrownBy(() -> service.answer("水位如何？", 999999L))
                .isInstanceOf(BusinessException.class)
                .hasMessage("水库不存在")
                .extracting("code")
                .isEqualTo(404);
    }
}
