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
 * P1 隐患四态闭环 HTTP 集成测试（改进方案 §7.2 P1 验收 + §6.3 数据范围扩展）：
 * 分派 → 提交 → 复核（通过/退回）全链路字段落库、已处理幂等 409、
 * 非责任人提交 403、被指派巡检人员的查询范围、非法优先级与过期期限 400、
 * 隐患位置（开题⑪）落库回显。测试数据运行时创建，事务自动回滚。
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class HazardWorkflowIntegrationTest {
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

    private Long createHazard(Actor reporter, Long reservoirId, String location) throws Exception {
        String body = "{\"reservoirId\":" + reservoirId
                + ",\"hazardTitle\":\"背水坡渗水\""
                + ",\"hazardContent\":\"高水位期渗水量增大\""
                + (location != null ? ",\"location\":\"" + location + "\"" : "")
                + "}";
        MvcResult result = mockMvc.perform(post("/hazards").header("Authorization", "Bearer " + reporter.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").exists())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data").path("id").asLong();
    }

    private String assignJson(Long assigneeId, LocalDate dueDate, String priority) {
        return "{\"assigneeId\":" + assigneeId
                + ",\"dueDate\":\"" + dueDate + "\""
                + (priority != null ? ",\"priority\":\"" + priority + "\"" : "")
                + "}";
    }

    /** 动作接口返回 ApiResponse<Void>，状态断言统一走详情查询 */
    private com.fasterxml.jackson.databind.JsonNode detailOf(Actor actor, Long hazardId) throws Exception {
        MvcResult result = mockMvc.perform(get("/hazards/" + hazardId)
                        .header("Authorization", "Bearer " + actor.token()))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data");
    }

    /** 分派 → 提交 → 退回 → 再提交 → 复核通过：全链路状态与字段断言 */
    @Test
    void shouldCompleteAssignSubmitRecheckLifecycle() throws Exception {
        Actor manager = createUser("p1mgr", 2L);
        Actor inspector = createUser("p1insp", 3L);
        Long reservoirId = createReservoir("四态闭环水库");
        Long hazardId = createHazard(inspector, reservoirId, "背水坡桩号 0+320");

        // 待处理 → 处理中：责任人/期限/分派时间/优先级落库
        mockMvc.perform(post("/hazards/" + hazardId + "/assign")
                        .header("Authorization", "Bearer " + manager.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(assignJson(inspector.id(), LocalDate.now().plusDays(3), "紧急")))
                .andExpect(status().isOk());
        var assigned = detailOf(manager, hazardId);
        assertEquals("处理中", assigned.path("processStatus").asText());
        assertEquals(inspector.id(), assigned.path("assigneeId").asLong());
        assertEquals("紧急", assigned.path("priority").asText());
        assertEquals(LocalDate.now().plusDays(3).toString(), assigned.path("dueDate").asText());
        assertTrue(assigned.path("assignTime").isTextual());

        // 处理中 → 待复核：责任人本人提交，submitTime/handlerId 写入
        mockMvc.perform(post("/hazards/" + hazardId + "/submit")
                        .header("Authorization", "Bearer " + inspector.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"result\":\"已布设导渗沟并加强观测\"}"))
                .andExpect(status().isOk());
        var submitted = detailOf(manager, hazardId);
        assertEquals("待复核", submitted.path("processStatus").asText());
        assertTrue(submitted.path("submitTime").isTextual());
        assertEquals(inspector.id(), submitted.path("handlerId").asLong());

        // 待复核 → 处理中：复核退回，submitTime 清空、recheck 字段保留
        mockMvc.perform(post("/hazards/" + hazardId + "/recheck")
                        .header("Authorization", "Bearer " + manager.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"passed\":false,\"result\":\"导渗沟断面不足，请返工\"}"))
                .andExpect(status().isOk());
        var rejected = detailOf(manager, hazardId);
        assertEquals("处理中", rejected.path("processStatus").asText());
        assertTrue(rejected.path("submitTime").isNull(), "退回后 submitTime 应被清空");
        assertEquals(false, rejected.path("recheckPassed").asBoolean());
        assertEquals(manager.id(), rejected.path("recheckId").asLong());
        assertTrue(rejected.path("recheckResult").asText().contains("返工"));

        // 处理中 → 待复核 → 已处理：复核通过，handle_time 齐全
        mockMvc.perform(post("/hazards/" + hazardId + "/submit")
                        .header("Authorization", "Bearer " + inspector.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"result\":\"返工完成，渗水量恢复正常\"}"))
                .andExpect(status().isOk());
        mockMvc.perform(post("/hazards/" + hazardId + "/recheck")
                        .header("Authorization", "Bearer " + manager.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"passed\":true,\"result\":\"复核通过，予以关闭\"}"))
                .andExpect(status().isOk());
        var closed = detailOf(manager, hazardId);
        assertEquals("已处理", closed.path("processStatus").asText());
        assertEquals(true, closed.path("recheckPassed").asBoolean());
        assertEquals(manager.id(), closed.path("recheckId").asLong());
        assertTrue(closed.path("recheckTime").isTextual());
        assertTrue(closed.path("handleTime").isTextual());
        assertEquals("复核通过，予以关闭", closed.path("recheckResult").asText());
    }

    /** 已处理为终态：再分派、再提交、再复核一律 409 */
    @Test
    void shouldReturn409ForAnyActionOnProcessedHazard() throws Exception {
        Actor manager = createUser("p1done", 2L);
        Actor inspector = createUser("p1done2", 3L);
        Long reservoirId = createReservoir("终态水库");
        Long hazardId = createHazard(inspector, reservoirId, null);
        mockMvc.perform(post("/hazards/" + hazardId + "/assign")
                        .header("Authorization", "Bearer " + manager.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(assignJson(inspector.id(), LocalDate.now().plusDays(1), null)))
                .andExpect(status().isOk());
        mockMvc.perform(post("/hazards/" + hazardId + "/submit")
                        .header("Authorization", "Bearer " + inspector.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"result\":\"已处理完毕\"}"))
                .andExpect(status().isOk());
        mockMvc.perform(post("/hazards/" + hazardId + "/recheck")
                        .header("Authorization", "Bearer " + manager.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"passed\":true,\"result\":\"通过\"}"))
                .andExpect(status().isOk());

        mockMvc.perform(post("/hazards/" + hazardId + "/assign")
                        .header("Authorization", "Bearer " + manager.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(assignJson(inspector.id(), LocalDate.now().plusDays(1), null)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value(409));
        mockMvc.perform(post("/hazards/" + hazardId + "/submit")
                        .header("Authorization", "Bearer " + inspector.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"result\":\"再次提交\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value(409));
        mockMvc.perform(post("/hazards/" + hazardId + "/recheck")
                        .header("Authorization", "Bearer " + manager.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"passed\":false,\"result\":\"退回\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value(409));
    }

    /** 提交处理限责任人本人或管理员：非责任人巡检员 403，被指派巡检员可提交 */
    @Test
    void shouldAllowOnlyAssigneeOrManagerToSubmit() throws Exception {
        Actor manager = createUser("p1auth", 2L);
        Actor assignee = createUser("p1auth2", 3L);
        Actor other = createUser("p1auth3", 3L);
        Long reservoirId = createReservoir("提交权限水库");
        Long hazardId = createHazard(manager, reservoirId, null);
        mockMvc.perform(post("/hazards/" + hazardId + "/assign")
                        .header("Authorization", "Bearer " + manager.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(assignJson(assignee.id(), LocalDate.now().plusDays(1), null)))
                .andExpect(status().isOk());

        mockMvc.perform(post("/hazards/" + hazardId + "/submit")
                        .header("Authorization", "Bearer " + other.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"result\":\"非责任人提交\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(403));
        mockMvc.perform(post("/hazards/" + hazardId + "/submit")
                        .header("Authorization", "Bearer " + assignee.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"result\":\"责任人提交\"}"))
                .andExpect(status().isOk());
        assertEquals("待复核", detailOf(assignee, hazardId).path("processStatus").asText());
    }

    /** 数据范围扩展（改进方案 §6.3）：被指派的巡检员可以看到并查看指派给自己的隐患 */
    @Test
    void shouldExposeAssignedHazardToAssigneeInspector() throws Exception {
        Actor manager = createUser("p1scope", 2L);
        Actor assignee = createUser("p1scope2", 3L);
        Long reservoirId = createReservoir("指派范围水库");
        Long hazardId = createHazard(manager, reservoirId, null);
        mockMvc.perform(post("/hazards/" + hazardId + "/assign")
                        .header("Authorization", "Bearer " + manager.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(assignJson(assignee.id(), LocalDate.now().plusDays(1), null)))
                .andExpect(status().isOk());

        mockMvc.perform(get("/hazards").header("Authorization", "Bearer " + assignee.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(1))
                .andExpect(jsonPath("$.data.records[0].id").value(hazardId))
                .andExpect(jsonPath("$.data.records[0].assigneeId").value(assignee.id()));
        mockMvc.perform(get("/hazards/" + hazardId).header("Authorization", "Bearer " + assignee.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.processStatus").value("处理中"));
    }

    /** 非法优先级与过期期限一律 400 */
    @Test
    void shouldRejectInvalidPriorityAndPastDueDate() throws Exception {
        Actor manager = createUser("p1valid", 2L);
        Actor inspector = createUser("p1valid2", 3L);
        Long reservoirId = createReservoir("分派校验水库");
        Long hazardId = createHazard(inspector, reservoirId, null);

        mockMvc.perform(post("/hazards/" + hazardId + "/assign")
                        .header("Authorization", "Bearer " + manager.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(assignJson(inspector.id(), LocalDate.now().plusDays(1), "加急")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("内部优先级只允许：一般、紧急"));
        mockMvc.perform(post("/hazards/" + hazardId + "/assign")
                        .header("Authorization", "Bearer " + manager.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(assignJson(inspector.id(), LocalDate.now().minusDays(1), null)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("办理期限不能早于今天"));
    }

    /** 隐患位置（开题⑪）：创建落库并在详情回显 */
    @Test
    void shouldPersistLocationOnCreate() throws Exception {
        Actor inspector = createUser("p1loc", 3L);
        Long reservoirId = createReservoir("位置水库");
        mockMvc.perform(post("/hazards").header("Authorization", "Bearer " + inspector.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reservoirId\":" + reservoirId
                                + ",\"hazardTitle\":\"坝顶裂缝\""
                                + ",\"location\":\"坝顶桩号 1+200\"}"))
                .andExpect(status().isOk());
        MvcResult result = mockMvc.perform(get("/hazards").header("Authorization", "Bearer " + inspector.token())
                        .param("reservoirId", String.valueOf(reservoirId)))
                .andExpect(status().isOk())
                .andReturn();
        assertEquals("坝顶桩号 1+200",
                objectMapper.readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8))
                        .path("data").path("records").path(0).path("location").asText());
    }
}
