package com.reservoir.apptest.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.reservoir.infrastructure.dao.po.ReservoirPO;
import com.reservoir.infrastructure.dao.po.SysUserPO;
import com.reservoir.infrastructure.dao.mapper.ReservoirMapper;
import com.reservoir.infrastructure.dao.mapper.SysUserMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * P2 事务回滚真实验证（改进方案 §7.2 P2："人为制造隐患插入失败，预警状态不变"）。
 *
 * <p>本类刻意不加 @Transactional：转隐患是真实服务事务，需在无外层测试事务的环境下
 * 制造 DB 层插入失败（临时把 hazard_record.hazard_title 缩为 VARCHAR(3) 触发 1406），
 * 验证预警侧不被部分提交。所有数据与 DDL 在 finally 中恢复与清理。
 * 注意：本类数据为真实提交，必须依赖 afterAll 式清理；执行顺序上与其他测试类隔离。
 */
@SpringBootTest
@AutoConfigureMockMvc
class P2RollbackIntegrationTest {

    @Autowired
    MockMvc mockMvc;
    @Autowired
    ObjectMapper objectMapper;
    @Autowired
    SysUserMapper userMapper;
    @Autowired
    ReservoirMapper reservoirMapper;
    @Autowired
    JdbcTemplate jdbcTemplate;

    private Long userId;
    private Long reservoirId;

    @AfterEach
    void cleanup() {
        // 顺序：先子表后父表；DDL 恢复与数据清理对真实提交的数据执行
        jdbcTemplate.update("DELETE FROM hazard_record WHERE reservoir_id = ?", reservoirId);
        jdbcTemplate.update("DELETE FROM warning_record WHERE reservoir_id = ?", reservoirId);
        jdbcTemplate.update("DELETE FROM monitor_data WHERE reservoir_id = ?", reservoirId);
        jdbcTemplate.update("DELETE FROM reservoir_info WHERE id = ?", reservoirId);
        jdbcTemplate.update("DELETE FROM sys_user WHERE id = ?", userId);
        jdbcTemplate.execute("ALTER TABLE hazard_record MODIFY hazard_title VARCHAR(100) NOT NULL");
    }

    @Test
    void shouldRollBackEverythingWhenHazardInsertFailsOnDatabase() throws Exception {
        // 真实提交的准备数据（无测试事务包裹）
        SysUserPO user = new SysUserPO();
        user.setUsername("p2rb" + System.nanoTime());
        user.setPasswordHash("$2a$10$tI.ko8eR/baqKJ4l3LRvD.y7mpuX1Zhw8fMiXNrzPQ4.qejDw5xqO");
        user.setRealName("P2回滚管理员");
        user.setRoleId(2L);
        user.setStatus(1);
        userMapper.insert(user);
        userId = user.getId();
        String token = login(user.getUsername());

        ReservoirPO reservoir = new ReservoirPO();
        reservoir.setReservoirName("P2回滚水库");
        reservoir.setWarningWaterLevel(new java.math.BigDecimal("42.00"));
        reservoirMapper.insert(reservoir);
        reservoirId = reservoir.getId();

        mockMvc.perform(post("/monitor-data")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reservoirId\":" + reservoirId
                                + ",\"monitorTime\":\"2026-12-10 08:00:00\",\"waterLevel\":42.50}"))
                .andExpect(status().isOk());
        MvcResult list = mockMvc.perform(get("/warnings")
                        .header("Authorization", "Bearer " + token)
                        .param("reservoirId", String.valueOf(reservoirId))
                        .param("processStatus", "未处理"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(1))
                .andReturn();
        Long warningId = objectMapper.readTree(list.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data").path("records").path(0).path("id").asLong();

        // 制造 DB 层插入失败：标题列临时缩容，隐患 INSERT 必然 1406
        jdbcTemplate.execute("ALTER TABLE hazard_record MODIFY hazard_title VARCHAR(3) NOT NULL");

        mockMvc.perform(put("/warnings/" + warningId + "/process")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"decision\":\"转隐患\",\"hazardTitle\":\"应回滚的隐患\"}"))
                // 数据库完整性异常统一兜底为 409，不再把原始 SQL 异常冒泡成 500
                .andExpect(status().isConflict());

        // 回滚断言：预警保持未处理、未处理预警未被删除、隐患无残留
        MvcResult after = mockMvc.perform(get("/warnings")
                        .header("Authorization", "Bearer " + token)
                        .param("reservoirId", String.valueOf(reservoirId)))
                .andExpect(status().isOk())
                .andReturn();
        var record = objectMapper.readTree(after.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data").path("records").path(0);
        assertEquals("未处理", record.path("processStatus").asText());
        assertTrue(record.path("hazardId").isNull());
        Integer hazardCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM hazard_record WHERE reservoir_id = ?", Integer.class, reservoirId);
        assertEquals(0, hazardCount);
    }

    private String login(String username) throws Exception {
        MvcResult result = mockMvc.perform(post("/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + username + "\",\"password\":\"123456\"}"))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data").path("token").asText();
    }
}
