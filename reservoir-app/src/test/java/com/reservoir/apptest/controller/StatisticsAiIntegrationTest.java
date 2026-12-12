package com.reservoir.apptest.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.reservoir.infrastructure.dao.po.EquipmentPO;
import com.reservoir.infrastructure.dao.po.HazardPO;
import com.reservoir.infrastructure.dao.po.MonitorDataPO;
import com.reservoir.infrastructure.dao.po.OperationLogPO;
import com.reservoir.infrastructure.dao.po.ReservoirPO;
import com.reservoir.infrastructure.dao.po.SysUserPO;
import com.reservoir.infrastructure.dao.po.WarningPO;
import com.reservoir.infrastructure.dao.mapper.EquipmentMapper;
import com.reservoir.infrastructure.dao.mapper.HazardMapper;
import com.reservoir.infrastructure.dao.mapper.MonitorDataMapper;
import com.reservoir.infrastructure.dao.mapper.OperationLogMapper;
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

import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 阶段五集成测试：看板统计的水库/时间范围正确性、INSPECTOR 403、
 * 未配置 AI Key 时本地报告生成与问答降级、AI 接口输入校验。
 * 测试数据运行时创建，事务自动回滚。
 *
 * @author kdoom
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class StatisticsAiIntegrationTest {
    static final String PASSWORD_HASH = "$2a$10$tI.ko8eR/baqKJ4l3LRvD.y7mpuX1Zhw8fMiXNrzPQ4.qejDw5xqO";

    @Autowired
    MockMvc mockMvc;
    @Autowired
    ObjectMapper objectMapper;
    @Autowired
    SysUserMapper userMapper;
    @Autowired
    OperationLogMapper operationLogMapper;
    @Autowired
    ReservoirMapper reservoirMapper;
    @Autowired
    MonitorDataMapper monitorMapper;
    @Autowired
    WarningMapper warningMapper;
    @Autowired
    HazardMapper hazardMapper;
    @Autowired
    EquipmentMapper equipmentMapper;

    private record Actor(Long id, String token) {
    }

    private Actor createUser(String prefix, long roleId) throws Exception {
        SysUserPO user = new SysUserPO();
        user.setUsername(prefix + System.nanoTime());
        user.setPasswordHash(PASSWORD_HASH);
        user.setRealName(prefix);
        user.setRoleId(roleId);
        user.setStatus(1);
        userMapper.insert(user);
        MvcResult result = mockMvc.perform(post("/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + user.getUsername() + "\",\"password\":\"123456\"}"))
                .andExpect(status().isOk())
                .andReturn();
        String token = objectMapper.readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data").path("token").asText();
        return new Actor(user.getId(), token);
    }

    private Long createReservoir(String name) {
        ReservoirPO reservoir = new ReservoirPO();
        reservoir.setReservoirName(name);
        reservoirMapper.insert(reservoir);
        return reservoir.getId();
    }

    private void createMonitor(Long reservoirId, String monitorTime, String waterLevel) {
        MonitorDataPO data = new MonitorDataPO();
        data.setReservoirId(reservoirId);
        data.setMonitorTime(java.time.LocalDateTime.parse(monitorTime.replace(' ', 'T')));
        data.setWaterLevel(new BigDecimal(waterLevel));
        monitorMapper.insert(data);
    }

    private void createWarning(Long reservoirId, String processStatus) {
        WarningPO warning = new WarningPO();
        warning.setReservoirId(reservoirId);
        warning.setWarningType("水位预警");
        warning.setProcessStatus(processStatus);
        warning.setCreateTime(java.time.LocalDateTime.now());
        warningMapper.insert(warning);
    }

    private void createHazard(Long reporterId, Long reservoirId, String processStatus) {
        HazardPO hazard = new HazardPO();
        hazard.setReservoirId(reservoirId);
        hazard.setReporterId(reporterId);
        hazard.setHazardTitle("统计测试隐患");
        hazard.setProcessStatus(processStatus);
        hazard.setReportTime(java.time.LocalDateTime.now());
        hazardMapper.insert(hazard);
    }

    private void createEquipment(Long reservoirId, String status) {
        EquipmentPO equipment = new EquipmentPO();
        equipment.setReservoirId(reservoirId);
        equipment.setEquipmentName("统计测试设备");
        equipment.setStatus(status);
        equipmentMapper.insert(equipment);
    }

    private JsonNode overviewData(String token, String startTime, String endTime) throws Exception {
        var request = get("/statistics/overview").header("Authorization", "Bearer " + token);
        if (startTime != null) request.param("startTime", startTime);
        if (endTime != null) request.param("endTime", endTime);
        MvcResult result = mockMvc.perform(request).andExpect(status().isOk()).andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data");
    }

    @Test
    void shouldReturnOverviewWithExplicitTimeAndStatusScopes() throws Exception {
        Actor manager = createUser("s5ovmgr", 2L);
        Actor inspector = createUser("s5ovinsp", 3L);
        JsonNode baseline = overviewData(manager.token(), "2026-09-15 00:00:00", "2026-09-18 00:00:00");
        JsonNode baselineAll = overviewData(manager.token(), null, null);

        Long r1 = createReservoir("统计甲库");
        Long r2 = createReservoir("统计乙库");
        createMonitor(r1, "2026-09-16 10:00:00", "100.00");
        createMonitor(r1, "2026-09-10 10:00:00", "90.00");
        createMonitor(r2, "2026-09-17 09:00:00", "110.00");
        createWarning(r1, "未处理");
        createWarning(r2, "已处理");
        createHazard(manager.id(), r1, "待处理");
        createHazard(manager.id(), r1, "处理中");
        createHazard(manager.id(), r2, "已处理");
        createEquipment(r1, "正常");
        createEquipment(r1, "故障");
        createEquipment(r2, "故障");

        JsonNode data = overviewData(manager.token(), "2026-09-15 00:00:00", "2026-09-18 00:00:00");
        assertEquals(baseline.path("monitorDataCount").asLong() + 2, data.path("monitorDataCount").asLong());
        // 请求参数为 startTime/endTime，生效范围回显在响应 monitorStartTime/monitorEndTime
        assertEquals("2026-09-15 00:00:00", data.path("monitorStartTime").asText().replace('T', ' '));
        assertEquals("2026-09-18 00:00:00", data.path("monitorEndTime").asText().replace('T', ' '));
        assertEquals(baseline.path("unprocessedWarningCount").asLong() + 1, data.path("unprocessedWarningCount").asLong());
        assertEquals(baseline.path("unprocessedHazardCount").asLong() + 2, data.path("unprocessedHazardCount").asLong());
        assertEquals(baseline.path("equipmentStatusSummary").path("正常").asLong() + 1,
                data.path("equipmentStatusSummary").path("正常").asLong());
        assertEquals(baseline.path("equipmentStatusSummary").path("故障").asLong() + 2,
                data.path("equipmentStatusSummary").path("故障").asLong());
        assertTrue(data.path("equipmentStatusSummary").has("维修中"));
        assertTrue(data.path("equipmentStatusSummary").has("停用"));
        // 不传时间范围时统计全部时段（含 2026-09-10 的那条）
        assertEquals(baselineAll.path("monitorDataCount").asLong() + 3,
                overviewData(manager.token(), null, null).path("monitorDataCount").asLong());

        mockMvc.perform(get("/statistics/overview").header("Authorization", "Bearer " + manager.token())
                        .param("startTime", "2026-09-18 00:00:00")
                        .param("endTime", "2026-09-15 00:00:00"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(400));
        mockMvc.perform(get("/statistics/overview").header("Authorization", "Bearer " + inspector.token()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(403));
    }

    @Test
    void shouldReturnTrendScopedToReservoirAndRange() throws Exception {
        Actor manager = createUser("s5trmgr", 2L);
        Actor inspector = createUser("s5trinsp", 3L);
        Long r1 = createReservoir("趋势甲库");
        Long r2 = createReservoir("趋势乙库");
        createMonitor(r1, "2026-09-17 09:30:00", "90.00");
        createMonitor(r1, "2026-09-17 10:00:00", "100.00");
        createMonitor(r1, "2026-09-17 11:00:00", "110.00");
        createMonitor(r2, "2026-09-17 10:30:00", "999.00");
        createMonitor(r1, "2026-09-16 08:00:00", "80.00");

        mockMvc.perform(get("/statistics/trend").header("Authorization", "Bearer " + manager.token())
                        .param("reservoirId", String.valueOf(r1))
                        .param("startTime", "2026-09-17 09:00:00")
                        .param("endTime", "2026-09-17 11:30:00"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.reservoirId").value(r1))
                .andExpect(jsonPath("$.data.points.length()").value(3))
                .andExpect(jsonPath("$.data.points[0].waterLevel").value(90.0))
                .andExpect(jsonPath("$.data.points[1].waterLevel").value(100.0))
                .andExpect(jsonPath("$.data.points[2].waterLevel").value(110.0))
                .andExpect(jsonPath("$.data.points[0].time").value(containsString("09:30:00")));

        mockMvc.perform(get("/statistics/trend").header("Authorization", "Bearer " + manager.token())
                        .param("reservoirId", String.valueOf(r1))
                        .param("startTime", "2026-09-17 09:00:00"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("请求参数缺失或格式不正确"));
        mockMvc.perform(get("/statistics/trend").header("Authorization", "Bearer " + manager.token())
                        .param("reservoirId", String.valueOf(r1))
                        .param("startTime", "2026-09-17 12:00:00")
                        .param("endTime", "2026-09-17 09:00:00"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("开始时间不能晚于结束时间"));
        mockMvc.perform(get("/statistics/trend").header("Authorization", "Bearer " + manager.token())
                        .param("reservoirId", "999999")
                        .param("startTime", "2026-09-17 09:00:00")
                        .param("endTime", "2026-09-17 11:30:00"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("水库不存在"));
        mockMvc.perform(get("/statistics/trend").header("Authorization", "Bearer " + inspector.token())
                        .param("reservoirId", String.valueOf(r1))
                        .param("startTime", "2026-09-17 09:00:00")
                        .param("endTime", "2026-09-17 11:30:00"))
                .andExpect(status().isForbidden());
    }

    @Test
    void shouldGenerateLocalReportWhenAiDisabled() throws Exception {
        Actor manager = createUser("s5aimgr", 2L);
        Actor inspector = createUser("s5aiinsp", 3L);
        Long reservoirId = createReservoir("本地报告水库");
        createMonitor(reservoirId, "2026-09-17 10:00:00", "130.00");
        createWarning(reservoirId, "未处理");

        mockMvc.perform(post("/ai/reports").header("Authorization", "Bearer " + manager.token())
                        .param("reservoirId", String.valueOf(reservoirId))
                        .param("reportType", "周报"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.reportType").value("周报"))
                .andExpect(jsonPath("$.data.reportTitle").value("本地报告水库周报运行报告"))
                .andExpect(jsonPath("$.data.generatedBy").value(manager.id()))
                .andExpect(jsonPath("$.data.reportContent").value(containsString("运行概况")))
                .andExpect(jsonPath("$.data.reportContent").value(containsString("风险提示")));

        mockMvc.perform(post("/ai/reports").header("Authorization", "Bearer " + manager.token())
                        .param("reservoirId", String.valueOf(reservoirId))
                        .param("reportType", "年报"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("报告类型只允许：日报、周报、月报"));
        mockMvc.perform(post("/ai/reports").header("Authorization", "Bearer " + manager.token())
                        .param("reservoirId", "999999"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("水库不存在"));
        mockMvc.perform(post("/ai/reports").header("Authorization", "Bearer " + inspector.token())
                        .param("reservoirId", String.valueOf(reservoirId)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(403));

        mockMvc.perform(get("/ai/reports").header("Authorization", "Bearer " + inspector.token())
                        .param("reservoirId", String.valueOf(reservoirId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(1))
                .andExpect(jsonPath("$.data.current").value(1))
                .andExpect(jsonPath("$.data.records[0].reportContent").exists());
        mockMvc.perform(get("/ai/reports").header("Authorization", "Bearer " + manager.token())
                        .param("reservoirId", "999999"))
                .andExpect(status().isNotFound());
    }

    @Test
    void shouldChatWithFallbackAndValidation() throws Exception {
        Actor manager = createUser("s5chmgr", 2L);
        Long reservoirId = createReservoir("问答水库");
        MvcResult result = mockMvc.perform(post("/ai/chat").header("Authorization", "Bearer " + manager.token())
                        .param("reservoirId", String.valueOf(reservoirId))
                        .param("question", "当前水位是否正常？"))
                .andExpect(status().isOk())
                .andReturn();
        String answer = objectMapper.readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data").path("answer").asText();
        assertTrue(!answer.isBlank());
        // 测试环境未配置 AI Key，应明确给出降级原因而不是假装正常回答
        String degraded = objectMapper.readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data").path("degradedReason").asText();
        assertTrue(!degraded.isBlank());

        // 问答应留一条操作日志，记录原问句与降级原因，事后可追溯"AI 当时看到了什么"
        OperationLogPO logRow = operationLogMapper.selectOne(
                new LambdaQueryWrapper<OperationLogPO>()
                        .eq(OperationLogPO::getModule, "AI")
                        .eq(OperationLogPO::getAction, "问答")
                        .orderByDesc(OperationLogPO::getId)
                        .last("LIMIT 1"));
        assertNotNull(logRow, "问答未写入操作日志");
        assertTrue(logRow.getDetail().contains("当前水位是否正常？"));
        assertTrue(logRow.getDetail().contains("未配置AI服务"));

        mockMvc.perform(post("/ai/chat").header("Authorization", "Bearer " + manager.token())
                        .param("reservoirId", String.valueOf(reservoirId))
                        .param("question", " "))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("问题不能为空"));
        mockMvc.perform(post("/ai/chat").header("Authorization", "Bearer " + manager.token())
                        .param("reservoirId", String.valueOf(reservoirId))
                        .param("question", "超".repeat(201)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("问题不能超过200字"));
        mockMvc.perform(post("/ai/chat").header("Authorization", "Bearer " + manager.token())
                        .param("reservoirId", "999999")
                        .param("question", "该水库情况如何？"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("水库不存在"));
    }
}
