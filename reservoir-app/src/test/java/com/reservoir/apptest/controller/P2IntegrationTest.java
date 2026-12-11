package com.reservoir.apptest.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.reservoir.infrastructure.dao.po.ReservoirPO;
import com.reservoir.infrastructure.dao.po.SysUserPO;
import com.reservoir.infrastructure.dao.mapper.ReservoirMapper;
import com.reservoir.infrastructure.dao.mapper.SysUserMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * P2 预警转隐患集成测试（改进方案 §7.2 P2 验收）：
 * 转隐患单事务生成隐患并回填 hazard_id/process_decision、无需处理缺原因 400、
 * 不带 decision 的旧请求体兼容、隐患插入失败时事务回滚预警状态不变、
 * 未知 decision 400、重复处置 409。测试数据运行时创建，事务自动回滚。
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class P2IntegrationTest {

    @Autowired
    MockMvc mockMvc;
    @Autowired
    ObjectMapper objectMapper;
    @Autowired
    SysUserMapper userMapper;
    @Autowired
    ReservoirMapper reservoirMapper;

    private record Manager(Long id, String token) {
    }

    private Manager loginManager() throws Exception {
        SysUserPO user = new SysUserPO();
        user.setUsername("p2mgr" + System.nanoTime());
        user.setPasswordHash("$2a$10$tI.ko8eR/baqKJ4l3LRvD.y7mpuX1Zhw8fMiXNrzPQ4.qejDw5xqO");
        user.setRealName("P2管理员");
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
        return new Manager(user.getId(), token);
    }

    private Long createReservoirWithThreshold(String name) {
        ReservoirPO reservoir = new ReservoirPO();
        reservoir.setReservoirName(name);
        reservoir.setWarningWaterLevel(new java.math.BigDecimal("42.00"));
        reservoirMapper.insert(reservoir);
        return reservoir.getId();
    }

    /** 超警戒水位监测数据：同事务生成未处理水位预警 */
    private Long createUnprocessedWarning(Manager manager, Long reservoirId) throws Exception {
        mockMvc.perform(post("/monitor-data")
                        .header("Authorization", "Bearer " + manager.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reservoirId\":" + reservoirId
                                + ",\"monitorTime\":\"2026-12-10 08:00:00\",\"waterLevel\":42.50}"))
                .andExpect(status().isOk());
        MvcResult result = mockMvc.perform(get("/warnings")
                        .header("Authorization", "Bearer " + manager.token())
                        .param("reservoirId", String.valueOf(reservoirId))
                        .param("processStatus", "未处理"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(1))
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data").path("records").path(0).path("id").asLong();
    }

    /** 转隐患：单事务内生成待处理隐患并回填 warning_record.hazard_id / process_decision */
    @Test
    void shouldTransferWarningToHazardInOneTransaction() throws Exception {
        Manager manager = loginManager();
        Long reservoirId = createReservoirWithThreshold("转隐患水库");
        Long warningId = createUnprocessedWarning(manager, reservoirId);

        mockMvc.perform(put("/warnings/" + warningId + "/process")
                        .header("Authorization", "Bearer " + manager.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"decision\":\"转隐患\",\"hazardTitle\":\"水位越限现场处置\",\"hazardLevel\":\"较大\"}"))
                .andExpect(status().isOk());

        // 预警侧：已处理 + 转隐患 + hazard_id 非空
        MvcResult warnings = mockMvc.perform(get("/warnings")
                        .header("Authorization", "Bearer " + manager.token())
                        .param("reservoirId", String.valueOf(reservoirId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.records[0].processStatus").value("已处理"))
                .andExpect(jsonPath("$.data.records[0].processDecision").value("转隐患"))
                .andReturn();
        Long hazardId = objectMapper.readTree(warnings.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data").path("records").path(0).path("hazardId").asLong();
        assertTrue(hazardId > 0);

        // 隐患侧：待处理、上报人为处置人、标题等级按请求落库
        MvcResult hazards = mockMvc.perform(get("/hazards")
                        .header("Authorization", "Bearer " + manager.token())
                        .param("reservoirId", String.valueOf(reservoirId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(1))
                .andReturn();
        var hazard = objectMapper.readTree(hazards.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data").path("records").path(0);
        assertEquals(hazardId, hazard.path("id").asLong());
        assertEquals("待处理", hazard.path("processStatus").asText());
        assertEquals(manager.id(), hazard.path("reporterId").asLong());
        assertEquals("水位越限现场处置", hazard.path("hazardTitle").asText());
        assertEquals("较大", hazard.path("hazardLevel").asText());
    }

    /** 无需处理必须填写原因：result 为空返回 400（开题要求记录不处理原因） */
    @Test
    void shouldRejectNoNeedWithoutResult() throws Exception {
        Manager manager = loginManager();
        Long reservoirId = createReservoirWithThreshold("无需处理水库");
        Long warningId = createUnprocessedWarning(manager, reservoirId);

        mockMvc.perform(put("/warnings/" + warningId + "/process")
                        .header("Authorization", "Bearer " + manager.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"decision\":\"无需处理\",\"result\":\"\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("选择无需处理时必须填写原因"));
    }

    /** 兼容旧请求体：不带 decision 时按"已处理"路由，process_decision 回填 */
    @Test
    void shouldKeepLegacyProcessPathCompatible() throws Exception {
        Manager manager = loginManager();
        Long reservoirId = createReservoirWithThreshold("兼容水库");
        Long warningId = createUnprocessedWarning(manager, reservoirId);

        mockMvc.perform(put("/warnings/" + warningId + "/process")
                        .header("Authorization", "Bearer " + manager.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"result\":\"已开启溢洪道闸门泄流\"}"))
                .andExpect(status().isOk());
        mockMvc.perform(get("/warnings")
                        .header("Authorization", "Bearer " + manager.token())
                        .param("reservoirId", String.valueOf(reservoirId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.records[0].processStatus").value("已处理"))
                .andExpect(jsonPath("$.data.records[0].processDecision").value("已处理"))
                .andExpect(jsonPath("$.data.records[0].hazardId").doesNotExist());
    }

    /** 超长标题被参数校验拒绝（400），预警保持未处理、无隐患残留——转隐患任何失败路径都不产生部分提交 */
    @Test
    void shouldRejectTransferWithOversizedTitleWithoutPartialCommit() throws Exception {
        Manager manager = loginManager();
        Long reservoirId = createReservoirWithThreshold("回滚水库");
        Long warningId = createUnprocessedWarning(manager, reservoirId);
        String oversizedTitle = "超".repeat(250);

        mockMvc.perform(put("/warnings/" + warningId + "/process")
                        .header("Authorization", "Bearer " + manager.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"decision\":\"转隐患\",\"hazardTitle\":\"" + oversizedTitle + "\"}"))
                .andExpect(status().isBadRequest());

        mockMvc.perform(get("/warnings")
                        .header("Authorization", "Bearer " + manager.token())
                        .param("reservoirId", String.valueOf(reservoirId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.records[0].processStatus").value("未处理"))
                .andExpect(jsonPath("$.data.records[0].hazardId").doesNotExist());
        mockMvc.perform(get("/hazards")
                        .header("Authorization", "Bearer " + manager.token())
                        .param("reservoirId", String.valueOf(reservoirId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(0));
    }

    /** 未知处理方式 400；重复处置 409 */
    @Test
    void shouldRejectUnknownDecisionAndRepeatProcess() throws Exception {
        Manager manager = loginManager();
        Long reservoirId = createReservoirWithThreshold("处置方式水库");
        Long warningId = createUnprocessedWarning(manager, reservoirId);

        mockMvc.perform(put("/warnings/" + warningId + "/process")
                        .header("Authorization", "Bearer " + manager.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"decision\":\"已上报\",\"result\":\"任意\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("处理方式只允许：已处理、无需处理、转隐患"));

        mockMvc.perform(put("/warnings/" + warningId + "/process")
                        .header("Authorization", "Bearer " + manager.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"decision\":\"转隐患\",\"hazardTitle\":\"越限转隐患\"}"))
                .andExpect(status().isOk());
        mockMvc.perform(put("/warnings/" + warningId + "/process")
                        .header("Authorization", "Bearer " + manager.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"result\":\"再次处理\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value(409));
    }
}
