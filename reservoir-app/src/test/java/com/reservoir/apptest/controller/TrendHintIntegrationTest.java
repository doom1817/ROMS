package com.reservoir.apptest.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.reservoir.infrastructure.dao.po.ReservoirPO;
import com.reservoir.infrastructure.dao.po.SysUserPO;
import com.reservoir.infrastructure.dao.po.WarningPO;
import com.reservoir.infrastructure.dao.mapper.ReservoirMapper;
import com.reservoir.infrastructure.dao.mapper.SysUserMapper;
import com.reservoir.infrastructure.dao.mapper.WarningMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * P0 趋势提示落库链路集成测试（改进方案 §7.2 P0 后三条验收）：
 * 保存触发趋势提示落库、同一条数据重复修改不重复落库、
 * 条件不再满足时未处理提示被删除。序列为完全确定的匀速上涨，
 * 趋势窗口以最新观测时刻为右端，不依赖墙钟时间；事务自动回滚。
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class TrendHintIntegrationTest {
    static final String PASSWORD_HASH = "$2a$10$tI.ko8eR/baqKJ4l3LRvD.y7mpuX1Zhw8fMiXNrzPQ4.qejDw5xqO";
    static final BigDecimal WARNING_LEVEL = new BigDecimal("42.00");
    /** 序列终点（过去时刻）：趋势窗口右端取它而非系统当前时间 */
    static final LocalDateTime SERIES_END = LocalDateTime.of(2026, 12, 10, 0, 0);
    static final DateTimeFormatter FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    static final String TREND_TYPE = "水位趋势提示";
    static final String HINT_LEVEL = "提示";

    @Autowired
    MockMvc mockMvc;
    @Autowired
    ObjectMapper objectMapper;
    @Autowired
    SysUserMapper userMapper;
    @Autowired
    ReservoirMapper reservoirMapper;
    @Autowired
    WarningMapper warningMapper;

    private record Manager(String token) {
    }

    private Manager loginManager() throws Exception {
        SysUserPO user = new SysUserPO();
        user.setUsername("trendmgr" + System.nanoTime());
        user.setPasswordHash(PASSWORD_HASH);
        user.setRealName("趋势管理员");
        user.setRoleId(2L);
        user.setStatus(1);
        userMapper.insert(user);
        MvcResult result = mockMvc.perform(post("/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + user.getUsername() + "\",\"password\":\"123456\"}"))
                .andExpect(status().isOk())
                .andReturn();
        String token = objectMapper.readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data").path("token").asText();
        return new Manager(token);
    }

    private Long createReservoir(String name) {
        ReservoirPO reservoir = new ReservoirPO();
        reservoir.setReservoirName(name);
        reservoir.setWarningWaterLevel(WARNING_LEVEL);
        reservoirMapper.insert(reservoir);
        return reservoir.getId();
    }

    /** 25 个小时点、0.1 m/h 匀速上涨至 41.60 m（低于警戒 42.00），6h 外推 42.20 m 越警戒 */
    private void createRisingSeries(String token, Long reservoirId) throws Exception {
        for (int i = 0; i < 25; i++) {
            LocalDateTime time = SERIES_END.minusHours(24 - i);
            String waterLevel = String.format("%.2f", 39.20 + 0.10 * i);
            String body = "{\"reservoirId\":" + reservoirId
                    + ",\"monitorTime\":\"" + FORMAT.format(time) + "\""
                    + ",\"waterLevel\":" + waterLevel + "}";
            mockMvc.perform(post("/monitor-data").header("Authorization", "Bearer " + token)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(body))
                    .andExpect(status().isOk());
        }
    }

    private Long latestMonitorDataId(String token, Long reservoirId) throws Exception {
        MvcResult result = mockMvc.perform(get("/monitor-data")
                        .header("Authorization", "Bearer " + token)
                        .param("reservoirId", String.valueOf(reservoirId))
                        .param("current", "1").param("size", "1"))
                .andExpect(status().isOk())
                .andReturn();
        // 列表按监测时间倒序，首条即最新观测
        return objectMapper.readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data").path("records").path(0).path("id").asLong();
    }

    private List<WarningPO> trendWarningsOf(Long reservoirId, Long monitorDataId, String processStatus) {
        return warningMapper.selectList(new LambdaQueryWrapper<WarningPO>()
                .eq(WarningPO::getReservoirId, reservoirId)
                .eq(WarningPO::getWarningType, TREND_TYPE)
                .eq(monitorDataId != null, WarningPO::getMonitorDataId, monitorDataId)
                .eq(processStatus != null, WarningPO::getProcessStatus, processStatus));
    }

    @Test
    void shouldSaveTrendHintWhenForecastReachesWarning() throws Exception {
        Manager manager = loginManager();
        Long reservoirId = createReservoir("趋势落库水库");
        createRisingSeries(manager.token(), reservoirId);

        // 落库出口：触发保存的监测数据生成"水位趋势提示/提示"未处理预警（多个触发点各挂一条）
        List<WarningPO> hints = trendWarningsOf(reservoirId, null, "未处理");
        assertTrue(hints.size() >= 1);

        // 最新一条观测（当前 41.60 m）对应的提示：外推 6h = 42.20 m 越警戒
        Long latestId = latestMonitorDataId(manager.token(), reservoirId);
        List<WarningPO> latestHints = trendWarningsOf(reservoirId, latestId, "未处理");
        assertEquals(1, latestHints.size());
        WarningPO hint = latestHints.get(0);
        assertEquals(HINT_LEVEL, hint.getWarningLevel());
        assertEquals(0, WARNING_LEVEL.compareTo(hint.getWarningThreshold()));
        assertEquals(0, new BigDecimal("42.20").compareTo(hint.getWarningValue()));
        assertEquals(latestId, hint.getMonitorDataId());
        assertTrue(hint.getWarningContent().contains("变化趋势"));
        assertTrue(hint.getWarningContent().contains("接近警戒水位"));

        // 实时查询出口：同一算法只计算不落库，返回可估计与正提前量
        mockMvc.perform(get("/monitor-data/trend-hint")
                        .header("Authorization", "Bearer " + manager.token())
                        .param("reservoirId", String.valueOf(reservoirId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.estimable").value(true))
                .andExpect(jsonPath("$.data.strategy").value("LINEAR_FALLBACK"))
                .andExpect(jsonPath("$.data.currentWaterLevel").value(41.60))
                .andExpect(jsonPath("$.data.warningWaterLevel").value(42.00));
    }

    @Test
    void shouldNotDuplicateTrendHintOnRepeatedUpdate() throws Exception {
        Manager manager = loginManager();
        Long reservoirId = createReservoir("趋势去重水库");
        createRisingSeries(manager.token(), reservoirId);
        Long latestId = latestMonitorDataId(manager.token(), reservoirId);
        assertEquals(1, trendWarningsOf(reservoirId, latestId, "未处理").size());

        // 以相同值重复修改同一条数据：先删未处理再重建，最终仍只有一条
        mockMvc.perform(put("/monitor-data/" + latestId).header("Authorization", "Bearer " + manager.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reservoirId\":" + reservoirId + ",\"waterLevel\":41.60}"))
                .andExpect(status().isOk());
        List<WarningPO> hints = trendWarningsOf(reservoirId, latestId, "未处理");
        assertEquals(1, hints.size());
    }

    @Test
    void shouldRemoveTrendHintWhenConditionNoLongerHolds() throws Exception {
        Manager manager = loginManager();
        Long reservoirId = createReservoir("趋势解除水库");
        createRisingSeries(manager.token(), reservoirId);
        Long latestId = latestMonitorDataId(manager.token(), reservoirId);
        assertEquals(1, trendWarningsOf(reservoirId, latestId, "未处理").size());

        // 当前水位达警戒线：趋势提示转由实测告警处理，未处理提示被删除且不再重建
        mockMvc.perform(put("/monitor-data/" + latestId).header("Authorization", "Bearer " + manager.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reservoirId\":" + reservoirId + ",\"waterLevel\":42.05}"))
                .andExpect(status().isOk());
        assertEquals(0, trendWarningsOf(reservoirId, latestId, "未处理").size());
        List<WarningPO> thresholdWarnings = warningMapper.selectList(new LambdaQueryWrapper<WarningPO>()
                .eq(WarningPO::getReservoirId, reservoirId)
                .eq(WarningPO::getMonitorDataId, latestId)
                .eq(WarningPO::getWarningType, "水位预警")
                .eq(WarningPO::getProcessStatus, "未处理"));
        assertEquals(1, thresholdWarnings.size());
        assertEquals("严重", thresholdWarnings.get(0).getWarningLevel());
    }
}
