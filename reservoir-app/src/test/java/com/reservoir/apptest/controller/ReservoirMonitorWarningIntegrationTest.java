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
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 阶段三集成测试：阈值边界判定、预警去重与重算、分页与时间范围校验、
 * 水库关联删除检查、预警处理。测试数据运行时创建，事务自动回滚。
 *
 * @author kdoom
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class ReservoirMonitorWarningIntegrationTest {
    static final String PASSWORD_HASH = "8d969eef6ecad3c29a3a629280e686cf0c3f5d5a86aff3ca12020c923adc6c92";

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

    private record Manager(Long id, String token) {
    }

    private Manager loginManager() throws Exception {
        SysUserPO user = new SysUserPO();
        user.setUsername("s3mgr" + System.nanoTime());
        user.setPasswordHash(PASSWORD_HASH);
        user.setRealName("阶段三管理员");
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

    private Long createReservoir(String name) {
        ReservoirPO reservoir = new ReservoirPO();
        reservoir.setReservoirName(name);
        reservoir.setWarningWaterLevel(new BigDecimal("125.00"));
        reservoir.setWarningRainfall(new BigDecimal("50.00"));
        reservoirMapper.insert(reservoir);
        return reservoir.getId();
    }

    private Long createMonitorData(String token, Long reservoirId, String waterLevel, String rainfall) throws Exception {
        String body = "{\"reservoirId\":" + reservoirId
                + ",\"monitorTime\":\"2026-09-17 10:00:00\""
                + ",\"waterLevel\":" + waterLevel + ",\"rainfall\":" + rainfall + "}";
        MvcResult result = mockMvc.perform(post("/monitor-data").header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").exists())
                .andReturn();
        String responseBody = result.getResponse().getContentAsString(StandardCharsets.UTF_8);
        return objectMapper.readTree(responseBody).path("data").path("id").asLong();
    }

    private List<WarningPO> warningsOf(Long reservoirId, String processStatus) {
        return warningMapper.selectList(new LambdaQueryWrapper<WarningPO>()
                .eq(WarningPO::getReservoirId, reservoirId)
                .eq(processStatus != null, WarningPO::getProcessStatus, processStatus));
    }

    @Test
    void shouldNotWarnWhenBelowThreshold() throws Exception {
        Manager manager = loginManager();
        Long reservoirId = createReservoir("低于阈值水库");
        createMonitorData(manager.token(), reservoirId, "124.99", "49.99");
        assertTrue(warningsOf(reservoirId, null).isEmpty());
    }

    @Test
    void shouldWarnWithLevelWhenValueEqualsOrExceedsThreshold() throws Exception {
        Manager manager = loginManager();
        Long reservoirId = createReservoir("等于阈值水库");
        Long monitorDataId = createMonitorData(manager.token(),reservoirId, "125.00", "50.00");
        List<WarningPO> warnings = warningsOf(reservoirId, "未处理");
        assertEquals(2, warnings.size());
        for (WarningPO warning : warnings) {
            assertEquals(monitorDataId, warning.getMonitorDataId());
            if ("水位预警".equals(warning.getWarningType())) {
                assertEquals("严重", warning.getWarningLevel());
            } else {
                assertEquals("雨量预警", warning.getWarningType());
                assertEquals("一般", warning.getWarningLevel());
            }
        }
    }

    @Test
    void shouldNotDuplicateWarningsOnRepeatedUpdate() throws Exception {
        Manager manager = loginManager();
        Long reservoirId = createReservoir("去重水库");
        Long monitorDataId = createMonitorData(manager.token(),reservoirId, "130.00", "10.00");
        assertEquals(1, warningsOf(reservoirId, "未处理").size());
        mockMvc.perform(put("/monitor-data/" + monitorDataId).header("Authorization", "Bearer " + manager.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reservoirId\":" + reservoirId + ",\"waterLevel\":131.00,\"rainfall\":10.00}"))
                .andExpect(status().isOk());
        List<WarningPO> warnings = warningsOf(reservoirId, "未处理");
        assertEquals(1, warnings.size());
        assertEquals(0, new BigDecimal("131.00").compareTo(warnings.get(0).getWarningValue()));
    }

    @Test
    void shouldRemoveUnprocessedButKeepProcessedOnRecompute() throws Exception {
        Manager manager = loginManager();
        Long reservoirId = createReservoir("重算水库");
        Long monitorDataId = createMonitorData(manager.token(),reservoirId, "130.00", "10.00");
        Long warningId = warningsOf(reservoirId, "未处理").get(0).getId();
        mockMvc.perform(put("/warnings/" + warningId + "/process").header("Authorization", "Bearer " + manager.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"result\":\"已通知值班人员泄洪\"}"))
                .andExpect(status().isOk());
        mockMvc.perform(put("/monitor-data/" + monitorDataId).header("Authorization", "Bearer " + manager.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reservoirId\":" + reservoirId + ",\"waterLevel\":100.00,\"rainfall\":10.00}"))
                .andExpect(status().isOk());
        assertTrue(warningsOf(reservoirId, "未处理").isEmpty());
        List<WarningPO> processed = warningsOf(reservoirId, "已处理");
        assertEquals(1, processed.size());
        assertEquals(monitorDataId, processed.get(0).getMonitorDataId());
    }

    @Test
    void shouldValidateTimeRangeAndReservoirOnMonitorQuery() throws Exception {
        Manager manager = loginManager();
        mockMvc.perform(get("/monitor-data").header("Authorization", "Bearer " + manager.token())
                        .param("startTime", "2026-09-17 12:00:00")
                        .param("endTime", "2026-09-17 08:00:00"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(400));
        mockMvc.perform(get("/monitor-data").header("Authorization", "Bearer " + manager.token())
                        .param("reservoirId", "999999"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value(404))
                .andExpect(jsonPath("$.message").value("水库不存在"));
    }

    @Test
    void shouldRejectMonitorDataWithoutAnyValueAndUnknownReservoir() throws Exception {
        Manager manager = loginManager();
        Long reservoirId = createReservoir("校验水库");
        mockMvc.perform(post("/monitor-data").header("Authorization", "Bearer " + manager.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reservoirId\":" + reservoirId + "}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("至少填写一项监测值（水位、雨量或库容）"));
        mockMvc.perform(post("/monitor-data").header("Authorization", "Bearer " + manager.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reservoirId\":999999,\"waterLevel\":100}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("水库不存在"));
    }

    @Test
    void shouldReturnPagedShapeForMonitorAndWarningQueries() throws Exception {
        Manager manager = loginManager();
        Long reservoirId = createReservoir("分页水库");
        createMonitorData(manager.token(), reservoirId, "100.00", "10.00");
        createMonitorData(manager.token(), reservoirId, "110.00", "20.00");
        createMonitorData(manager.token(), reservoirId, "130.00", "30.00");
        mockMvc.perform(get("/monitor-data").header("Authorization", "Bearer " + manager.token())
                        .param("reservoirId", String.valueOf(reservoirId))
                        .param("current", "1").param("size", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(3))
                .andExpect(jsonPath("$.data.current").value(1))
                .andExpect(jsonPath("$.data.size").value(2))
                .andExpect(jsonPath("$.data.records.length()").value(2));
        mockMvc.perform(get("/warnings").header("Authorization", "Bearer " + manager.token())
                        .param("reservoirId", String.valueOf(reservoirId))
                        .param("processStatus", "未处理"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(1))
                .andExpect(jsonPath("$.data.records[0].warningType").value("水位预警"));
    }

    @Test
    void shouldReturn409WhenReservoirHasReferencesBut200WhenEmpty() throws Exception {
        Manager manager = loginManager();
        Long usedReservoirId = createReservoir("有关联水库");
        createMonitorData(manager.token(),usedReservoirId, "100.00", "10.00");
        mockMvc.perform(delete("/reservoirs/" + usedReservoirId).header("Authorization", "Bearer " + manager.token()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value(409));
        Long emptyReservoirId = createReservoir("空水库");
        mockMvc.perform(delete("/reservoirs/" + emptyReservoirId).header("Authorization", "Bearer " + manager.token()))
                .andExpect(status().isOk());
        mockMvc.perform(get("/reservoirs/" + emptyReservoirId).header("Authorization", "Bearer " + manager.token()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("水库不存在"));
    }

    @Test
    void shouldProcessWarningWithHandlerAndRejectRepeatAndMissing() throws Exception {
        Manager manager = loginManager();
        Long reservoirId = createReservoir("处理水库");
        createMonitorData(manager.token(), reservoirId, "130.00", "10.00");
        Long warningId = warningsOf(reservoirId, "未处理").get(0).getId();
        mockMvc.perform(put("/warnings/999999/process").header("Authorization", "Bearer " + manager.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"result\":\"x\"}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("预警不存在"));
        mockMvc.perform(put("/warnings/" + warningId + "/process").header("Authorization", "Bearer " + manager.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"result\":\"开启泄洪闸门\"}"))
                .andExpect(status().isOk());
        WarningPO processed = warningMapper.selectById(warningId);
        assertEquals("已处理", processed.getProcessStatus());
        assertEquals(manager.id(), processed.getHandlerId());
        assertEquals("开启泄洪闸门", processed.getProcessResult());
        assertNotNull(processed.getProcessTime());
        mockMvc.perform(put("/warnings/" + warningId + "/process").header("Authorization", "Bearer " + manager.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"result\":\"再次处理\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value(409));
    }

    @Test
    void shouldReturnStatisticsAnd404ForUnknownReservoir() throws Exception {
        Manager manager = loginManager();
        Long reservoirId = createReservoir("统计水库");
        createMonitorData(manager.token(), reservoirId, "100.00", "10.00");
        createMonitorData(manager.token(), reservoirId, "120.00", "30.00");
        mockMvc.perform(get("/monitor-data/statistics").header("Authorization", "Bearer " + manager.token())
                        .param("reservoirId", String.valueOf(reservoirId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.dataCount").value(2))
                .andExpect(jsonPath("$.data.maxWaterLevel").value(120.0))
                .andExpect(jsonPath("$.data.averageRainfall").value(20.0));
        mockMvc.perform(get("/monitor-data/statistics").header("Authorization", "Bearer " + manager.token())
                        .param("reservoirId", "999999"))
                .andExpect(status().isNotFound());
    }

    @Test
    void shouldDeleteMonitorDataWithUnprocessedWarnings() throws Exception {
        Manager manager = loginManager();
        Long reservoirId = createReservoir("删除监测水库");
        Long monitorDataId = createMonitorData(manager.token(),reservoirId, "130.00", "10.00");
        assertEquals(1, warningsOf(reservoirId, "未处理").size());
        mockMvc.perform(delete("/monitor-data/" + monitorDataId).header("Authorization", "Bearer " + manager.token()))
                .andExpect(status().isOk());
        assertTrue(warningsOf(reservoirId, null).isEmpty());
        mockMvc.perform(delete("/monitor-data/" + monitorDataId).header("Authorization", "Bearer " + manager.token()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("监测数据不存在"));
        assertNotNull(reservoirMapper.selectById(reservoirId));
    }
}
