package com.reservoir.apptest.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.reservoir.domain.monitor.adapter.repository.IMonitorDataRepository;
import com.reservoir.domain.monitor.model.entity.MonitorDataEntity;
import com.reservoir.infrastructure.dao.mapper.OperationLogMapper;
import com.reservoir.infrastructure.dao.mapper.ReservoirMapper;
import com.reservoir.infrastructure.dao.mapper.SysUserMapper;
import com.reservoir.infrastructure.dao.po.OperationLogPO;
import com.reservoir.infrastructure.dao.po.ReservoirPO;
import com.reservoir.infrastructure.dao.po.SysUserPO;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * V2.1 下篇工程打磨（1.1 ~ 1.4）集成验证：
 * 登录/登出审计留痕、AI 生成报告返回 DTO 契约、水库警戒水位不低于正常蓄水位校验、
 * 作废监测记录回读保留作废详情字段。
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class EngineeringPolishIntegrationTest {

    private static final String BCRYPT_HASH =
            "$2a$10$tI.ko8eR/baqKJ4l3LRvD.y7mpuX1Zhw8fMiXNrzPQ4.qejDw5xqO";

    @Autowired
    MockMvc mockMvc;
    @Autowired
    ObjectMapper objectMapper;
    @Autowired
    SysUserMapper userMapper;
    @Autowired
    ReservoirMapper reservoirMapper;
    @Autowired
    OperationLogMapper operationLogMapper;
    @Autowired
    IMonitorDataRepository monitorDataRepository;

    private record Actor(Long id, String username, String token) {
    }

    private Actor createAndLogin(String prefix, long roleId) throws Exception {
        SysUserPO u = new SysUserPO();
        u.setUsername(prefix + System.nanoTime());
        u.setPasswordHash(BCRYPT_HASH);
        u.setRealName(prefix);
        u.setRoleId(roleId);
        u.setStatus(1);
        userMapper.insert(u);

        MvcResult res = mockMvc.perform(post("/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + u.getUsername() + "\",\"password\":\"123456\"}"))
                .andExpect(status().isOk())
                .andReturn();
        String token = objectMapper.readTree(res.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data").path("token").asText();
        return new Actor(u.getId(), u.getUsername(), token);
    }

    @Test
    void shouldAuditLoginAndLogoutWithoutSensitiveInfo() throws Exception {
        Actor mgr = createAndLogin("auditmgr", 2L);

        mockMvc.perform(post("/auth/logout")
                        .header("Authorization", "Bearer " + mgr.token()))
                .andExpect(status().isOk());

        List<OperationLogPO> logs = operationLogMapper.selectList(new LambdaQueryWrapper<OperationLogPO>()
                .eq(OperationLogPO::getUserId, mgr.id())
                .eq(OperationLogPO::getModule, "认证")
                .orderByAsc(OperationLogPO::getId));

        assertThat(logs).hasSize(2);
        assertThat(logs.get(0).getAction()).isEqualTo("登录");
        assertThat(logs.get(1).getAction()).isEqualTo("登出");
        for (OperationLogPO log : logs) {
            assertThat(log.getDetail()).doesNotContain("123456");
            assertThat(log.getDetail()).doesNotContain(mgr.token());
        }
    }

    @Test
    void shouldReturnDtoContractOnAiReportGenerate() throws Exception {
        Actor mgr = createAndLogin("airepmgr", 2L);
        ReservoirPO r = new ReservoirPO();
        r.setReservoirName("DTO校验水库");
        reservoirMapper.insert(r);

        MvcResult res = mockMvc.perform(post("/ai/reports")
                        .header("Authorization", "Bearer " + mgr.token())
                        .param("reservoirId", String.valueOf(r.getId()))
                        .param("reportType", "日报"))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode data = objectMapper.readTree(res.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data");
        assertThat(data.has("id")).isTrue();
        assertThat(data.has("reportContent")).isTrue();
        // 返回 AiReportResponse DTO，不暴露实体内部未持久化字段
        assertThat(data.has("voided")).isFalse();
        assertThat(data.has("version")).isFalse();
    }

    @Test
    void shouldRejectReservoirWhenWarningWaterLevelBelowNormal() throws Exception {
        Actor admin = createAndLogin("resadm", 1L);

        mockMvc.perform(post("/reservoirs")
                        .header("Authorization", "Bearer " + admin.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reservoirName\":\"非法阈值水库\",\"normalWaterLevel\":120.00,\"warningWaterLevel\":115.00}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("警戒水位不能低于正常蓄水位"));
    }

    @Test
    void shouldPreserveVoidMetadataWhenReadingVoidedMonitorData() throws Exception {
        Actor mgr = createAndLogin("voidmgr", 2L);
        ReservoirPO r = new ReservoirPO();
        r.setReservoirName("作废详情水库");
        reservoirMapper.insert(r);

        MvcResult created = mockMvc.perform(post("/monitor-data")
                        .header("Authorization", "Bearer " + mgr.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reservoirId\":" + r.getId()
                                + ",\"monitorTime\":\"2026-12-10 10:00:00\",\"waterLevel\":88.50}"))
                .andExpect(status().isOk())
                .andReturn();
        Long id = objectMapper.readTree(created.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data").path("id").asLong();

        mockMvc.perform(post("/monitor-data/" + id + "/void")
                        .header("Authorization", "Bearer " + mgr.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"录入串行\"}"))
                .andExpect(status().isOk());

        MonitorDataEntity loaded = monitorDataRepository.findById(id).orElseThrow();
        assertThat(loaded.isVoided()).isTrue();
        assertThat(loaded.getVoidReason()).isEqualTo("录入串行");
        assertThat(loaded.getVoidedBy()).isEqualTo(mgr.id());
        assertThat(loaded.getVoidTime()).isNotNull();
    }
}
