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
import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * P3 全过程追溯 HTTP 集成测试（改进方案 §5.1 与 §7.2 P3 验收）：
 * 隐患一次完整流转（上报→分派→提交→复核）产生逐条可读的操作日志、
 * 详情接口按 targetType + targetId 能取到该记录的全过程轨迹、
 * 变更留痕带出旧值→新值、巡检人员无权查询日志、时间范围倒置返回 400。
 * 测试数据运行时创建，事务自动回滚。
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class OperationLogIntegrationTest {
    static final String PASSWORD_HASH = "$2a$10$tI.ko8eR/baqKJ4l3LRvD.y7mpuX1Zhw8fMiXNrzPQ4.qejDw5xqO";

    @Autowired
    MockMvc mockMvc;
    @Autowired
    ObjectMapper objectMapper;
    @Autowired
    SysUserMapper userMapper;
    @Autowired
    ReservoirMapper reservoirMapper;

    private record Actor(Long id, String token) {
    }

    private Actor createUser(String prefix, Long roleId) throws Exception {
        SysUserPO row = new SysUserPO();
        row.setUsername(prefix);
        row.setPasswordHash(PASSWORD_HASH);
        row.setRealName(prefix);
        row.setRoleId(roleId);
        row.setStatus(1);
        userMapper.insert(row);
        return new Actor(row.getId(), login(prefix));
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

    private Long createReservoir(String name) {
        ReservoirPO po = new ReservoirPO();
        po.setReservoirName(name);
        po.setLocation("测试位置");
        reservoirMapper.insert(po);
        return po.getId();
    }

    private Long createHazard(Actor reporter, Long reservoirId, String title) throws Exception {
        MvcResult result = mockMvc.perform(post("/hazards")
                        .header("Authorization", "Bearer " + reporter.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reservoirId\":" + reservoirId + ",\"hazardTitle\":\"" + title + "\"}"))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data").path("id").asLong();
    }

    @Test
    void shouldRecordFullTraceAcrossFourStateWorkflow() throws Exception {
        Actor manager = createUser("p3mgr", 2L);
        Actor inspector = createUser("p3insp", 3L);
        Long reservoirId = createReservoir("追溯水库");
        Long hazardId = createHazard(inspector, reservoirId, "背水坡渗水");

        String dueDate = LocalDate.now().plusDays(3).toString();
        mockMvc.perform(post("/hazards/" + hazardId + "/assign")
                        .header("Authorization", "Bearer " + manager.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"assigneeId\":" + inspector.id() + ",\"dueDate\":\"" + dueDate
                                + "\",\"priority\":\"紧急\"}"))
                .andExpect(status().isOk());
        mockMvc.perform(post("/hazards/" + hazardId + "/submit")
                        .header("Authorization", "Bearer " + inspector.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"result\":\"已铺设导流管\"}"))
                .andExpect(status().isOk());
        mockMvc.perform(post("/hazards/" + hazardId + "/recheck")
                        .header("Authorization", "Bearer " + manager.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"passed\":true,\"result\":\"渗水已控制\"}"))
                .andExpect(status().isOk());

        // 四个动作各一条日志，按时间倒序返回
        MvcResult logs = mockMvc.perform(get("/logs")
                        .header("Authorization", "Bearer " + manager.token())
                        .param("targetType", "HAZARD")
                        .param("targetId", String.valueOf(hazardId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(4))
                .andReturn();
        var records = objectMapper.readTree(logs.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data").path("records");
        assertEquals("复核", records.get(0).path("action").asText());
        assertEquals("提交处理", records.get(1).path("action").asText());
        assertEquals("分派", records.get(2).path("action").asText());
        assertEquals("上报", records.get(3).path("action").asText());
        assertEquals("隐患", records.get(0).path("module").asText());
        assertEquals(hazardId, records.get(0).path("targetId").asLong());

        // 分派日志带出状态与责任人变更的旧值→新值
        String assignDetail = records.get(2).path("detail").asText();
        assertTrue(assignDetail.contains("待处理"), "分派日志应记录原状态：" + assignDetail);
        assertTrue(assignDetail.contains("处理中"), "分派日志应记录新状态：" + assignDetail);
        assertTrue(assignDetail.contains("责任人"), "分派日志应记录责任人变更：" + assignDetail);
        assertTrue(assignDetail.contains("→"), "变更摘要应使用旧值→新值格式：" + assignDetail);

        // 复核日志带出结论
        String recheckDetail = records.get(0).path("detail").asText();
        assertTrue(recheckDetail.contains("复核结论"), "复核日志应记录通过/退回：" + recheckDetail);
        assertTrue(recheckDetail.contains("已处理"), "复核日志应记录终态：" + recheckDetail);
    }

    @Test
    void shouldRecordModificationWithBeforeAndAfterValues() throws Exception {
        Actor manager = createUser("p3mgr2", 2L);
        Long reservoirId = createReservoir("监测修订水库");
        MvcResult created = mockMvc.perform(post("/monitor-data")
                        .header("Authorization", "Bearer " + manager.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reservoirId\":" + reservoirId + ",\"waterLevel\":147.20,"
                                + "\"monitorTime\":\"2026-12-10 08:00:00\"}"))
                .andExpect(status().isOk())
                .andReturn();
        Long dataId = objectMapper.readTree(created.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data").path("id").asLong();

        // 直接用 PUT 修改水位，验证留痕带出旧值→新值
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .put("/monitor-data/" + dataId)
                        .header("Authorization", "Bearer " + manager.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reservoirId\":" + reservoirId + ",\"waterLevel\":147.85,"
                                + "\"monitorTime\":\"2026-12-10 08:00:00\"}"))
                .andExpect(status().isOk());

        MvcResult logs = mockMvc.perform(get("/logs")
                        .header("Authorization", "Bearer " + manager.token())
                        .param("targetType", "MONITOR_DATA")
                        .param("targetId", String.valueOf(dataId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(2))
                .andReturn();
        var records = objectMapper.readTree(logs.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data").path("records");
        assertEquals("修改", records.get(0).path("action").asText());
        String detail = records.get(0).path("detail").asText();
        assertTrue(detail.contains("147.20"), "留痕应包含修改前水位：" + detail);
        assertTrue(detail.contains("147.85"), "留痕应包含修改后水位：" + detail);
    }

    @Test
    void shouldDenyInspectorAndValidateTimeRange() throws Exception {
        Actor manager = createUser("p3mgr3", 2L);
        Actor inspector = createUser("p3insp3", 3L);

        // 巡检人员无日志查询权限
        mockMvc.perform(get("/logs").header("Authorization", "Bearer " + inspector.token()))
                .andExpect(status().isForbidden());

        // 未登录 401
        mockMvc.perform(get("/logs"))
                .andExpect(status().isUnauthorized());

        // 时间范围倒置 400
        mockMvc.perform(get("/logs")
                        .header("Authorization", "Bearer " + manager.token())
                        .param("startTime", "2026-12-11 12:00:00")
                        .param("endTime", "2026-12-10 12:00:00"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("开始时间不能晚于结束时间"));
    }
}
