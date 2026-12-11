package com.reservoir.apptest.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.reservoir.infrastructure.dao.po.EquipmentPO;
import com.reservoir.infrastructure.dao.po.HazardPO;
import com.reservoir.infrastructure.dao.po.InspectionPO;
import com.reservoir.infrastructure.dao.po.ReservoirPO;
import com.reservoir.infrastructure.dao.po.SysUserPO;
import com.reservoir.infrastructure.dao.mapper.EquipmentMapper;
import com.reservoir.infrastructure.dao.mapper.HazardMapper;
import com.reservoir.infrastructure.dao.mapper.InspectionMapper;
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
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 阶段四集成测试：设备/巡检/隐患的枚举校验、身份绑定、INSPECTOR 数据范围、
 * 隐患状态流转与分页过滤。测试数据运行时创建，事务自动回滚。
 *
 * @author kdoom
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class EquipmentInspectionHazardIntegrationTest {
    static final String PASSWORD_HASH = "$2a$10$tI.ko8eR/baqKJ4l3LRvD.y7mpuX1Zhw8fMiXNrzPQ4.qejDw5xqO";

    @Autowired
    MockMvc mockMvc;
    @Autowired
    ObjectMapper objectMapper;
    @Autowired
    SysUserMapper userMapper;
    @Autowired
    ReservoirMapper reservoirMapper;
    @Autowired
    EquipmentMapper equipmentMapper;
    @Autowired
    InspectionMapper inspectionMapper;
    @Autowired
    HazardMapper hazardMapper;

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

    private Long createEquipment(Actor actor, Long reservoirId, String name, String type, String status) throws Exception {
        String body = "{\"reservoirId\":" + reservoirId + ",\"equipmentName\":\"" + name + "\""
                + (type == null ? "" : ",\"equipmentType\":\"" + type + "\"")
                + (status == null ? "" : ",\"status\":\"" + status + "\"") + "}";
        MvcResult result = mockMvc.perform(post("/equipment").header("Authorization", "Bearer " + actor.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").exists())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data").path("id").asLong();
    }

    private Long createInspection(Actor actor, Long reservoirId, String status, String time) throws Exception {
        String body = "{\"reservoirId\":" + reservoirId
                + (status == null ? "" : ",\"status\":\"" + status + "\"")
                + (time == null ? "" : ",\"inspectionTime\":\"" + time + "\"") + "}";
        MvcResult result = mockMvc.perform(post("/inspections").header("Authorization", "Bearer " + actor.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data").path("id").asLong();
    }

    private Long createHazard(Actor actor, Long reservoirId, String title, String level) throws Exception {
        String body = "{\"reservoirId\":" + reservoirId + ",\"hazardTitle\":\"" + title + "\""
                + (level == null ? "" : ",\"hazardLevel\":\"" + level + "\"") + "}";
        MvcResult result = mockMvc.perform(post("/hazards").header("Authorization", "Bearer " + actor.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data").path("id").asLong();
    }

    @Test
    void shouldValidateEquipmentStatusAndReservoirOnCreate() throws Exception {
        Actor manager = createUser("s4eqmgr", 2L);
        Long reservoirId = createReservoir("设备校验水库");
        mockMvc.perform(post("/equipment").header("Authorization", "Bearer " + manager.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reservoirId\":" + reservoirId + ",\"equipmentName\":\"闸门\",\"status\":\"报废\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("设备状态只允许：正常、故障、维修中、停用"));
        mockMvc.perform(post("/equipment").header("Authorization", "Bearer " + manager.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reservoirId\":999999,\"equipmentName\":\"闸门\"}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("水库不存在"));
        Long id = createEquipment(manager, reservoirId, "备用发电机", null, null);
        assertEquals("正常", equipmentMapper.selectById(id).getStatus());
    }

    @Test
    void shouldManageEquipmentLifecycleWithPagingAndFilters() throws Exception {
        Actor manager = createUser("s4eqmgr2", 2L);
        Actor inspector = createUser("s4eqinsp", 3L);
        Long reservoirId = createReservoir("设备台账水库");
        Long gateId = createEquipment(manager, reservoirId, "进水闸门", "闸门", "故障");
        createEquipment(manager, reservoirId, "坝顶摄像头", "视频监控", null);

        mockMvc.perform(get("/equipment").header("Authorization", "Bearer " + manager.token())
                        .param("reservoirId", String.valueOf(reservoirId))
                        .param("equipmentType", "闸门"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(1))
                .andExpect(jsonPath("$.data.records[0].equipmentName").value("进水闸门"));
        mockMvc.perform(get("/equipment").header("Authorization", "Bearer " + manager.token())
                        .param("reservoirId", String.valueOf(reservoirId))
                        .param("status", "故障"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(1));
        mockMvc.perform(get("/equipment").header("Authorization", "Bearer " + manager.token())
                        .param("reservoirId", String.valueOf(reservoirId))
                        .param("current", "1").param("size", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(2))
                .andExpect(jsonPath("$.data.size").value(1))
                .andExpect(jsonPath("$.data.records.length()").value(1));

        mockMvc.perform(put("/equipment/" + gateId).header("Authorization", "Bearer " + manager.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reservoirId\":" + reservoirId + ",\"equipmentName\":\"进水闸门\",\"status\":\"维修中\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("维修中"));
        mockMvc.perform(get("/equipment/" + gateId).header("Authorization", "Bearer " + inspector.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.equipmentName").value("进水闸门"));
        mockMvc.perform(delete("/equipment/" + gateId).header("Authorization", "Bearer " + manager.token()))
                .andExpect(status().isOk());
        mockMvc.perform(get("/equipment/" + gateId).header("Authorization", "Bearer " + manager.token()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("设备不存在"));

        mockMvc.perform(get("/equipment").header("Authorization", "Bearer " + inspector.token()))
                .andExpect(status().isOk());
        mockMvc.perform(post("/equipment").header("Authorization", "Bearer " + inspector.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reservoirId\":" + reservoirId + ",\"equipmentName\":\"越权设备\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(403));
    }

    @Test
    void shouldBindInspectorAndValidateInspectionCreate() throws Exception {
        Actor manager = createUser("s4insmgr", 2L);
        Long reservoirId = createReservoir("巡检校验水库");
        String body = "{\"reservoirId\":" + reservoirId + ",\"inspectorId\":999999"
                + ",\"status\":\"异常\",\"inspectionTime\":\"2026-09-17 08:00:00\"}";
        MvcResult result = mockMvc.perform(post("/inspections").header("Authorization", "Bearer " + manager.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andReturn();
        Long id = objectMapper.readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data").path("id").asLong();
        InspectionPO saved = inspectionMapper.selectById(id);
        assertEquals(manager.id(), saved.getInspectorId());
        assertEquals("异常", saved.getStatus());

        mockMvc.perform(post("/inspections").header("Authorization", "Bearer " + manager.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reservoirId\":" + reservoirId + ",\"status\":\"坏\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("巡检状态只允许：正常、异常、无法检查"));
        mockMvc.perform(post("/inspections").header("Authorization", "Bearer " + manager.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reservoirId\":999999}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("水库不存在"));
        mockMvc.perform(get("/inspections").header("Authorization", "Bearer " + manager.token())
                        .param("startTime", "2026-09-17 12:00:00")
                        .param("endTime", "2026-09-17 08:00:00"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(400));
        mockMvc.perform(get("/inspections").header("Authorization", "Bearer " + manager.token())
                        .param("startTime", "2026-09-17 07:00:00")
                        .param("endTime", "2026-09-17 09:00:00"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(1));
    }

    @Test
    void shouldLimitInspectorScopeToOwnInspections() throws Exception {
        Actor manager = createUser("s4scmgr", 2L);
        Actor inspectorA = createUser("s4sca", 3L);
        Actor inspectorB = createUser("s4scb", 3L);
        Long reservoirId = createReservoir("巡检范围水库");
        Long recordA = createInspection(inspectorA, reservoirId, "正常", null);
        Long recordB = createInspection(inspectorB, reservoirId, "正常", null);
        createInspection(manager, reservoirId, "正常", null);

        mockMvc.perform(get("/inspections").header("Authorization", "Bearer " + inspectorA.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(1))
                .andExpect(jsonPath("$.data.records[0].inspectorId").value(inspectorA.id()));
        mockMvc.perform(get("/inspections/" + recordB).header("Authorization", "Bearer " + inspectorA.token()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("巡检记录不存在"));
        mockMvc.perform(put("/inspections/" + recordB).header("Authorization", "Bearer " + inspectorA.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reservoirId\":" + reservoirId + ",\"inspectionResult\":\"越权修改\"}"))
                .andExpect(status().isNotFound());
        mockMvc.perform(put("/inspections/" + recordA).header("Authorization", "Bearer " + inspectorA.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reservoirId\":" + reservoirId + ",\"inspectionResult\":\"自行补充\",\"status\":\"异常\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.inspectorId").value(inspectorA.id()));
        assertEquals("异常", inspectionMapper.selectById(recordA).getStatus());

        mockMvc.perform(get("/inspections").header("Authorization", "Bearer " + manager.token())
                        .param("reservoirId", String.valueOf(reservoirId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(3));
        mockMvc.perform(delete("/inspections/" + recordA).header("Authorization", "Bearer " + inspectorA.token()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(403));
        mockMvc.perform(delete("/inspections/" + recordA).header("Authorization", "Bearer " + manager.token()))
                .andExpect(status().isOk());
        mockMvc.perform(get("/inspections/" + recordA).header("Authorization", "Bearer " + manager.token()))
                .andExpect(status().isNotFound());
    }

    @Test
    void shouldProcessHazardThroughTransitions() throws Exception {
        Actor manager = createUser("s4hzmgr", 2L);
        Actor inspector = createUser("s4hzinsp", 3L);
        Actor otherInspector = createUser("s4hzother", 3L);
        Long reservoirId = createReservoir("隐患流转水库");
        Long hazardId = createHazard(inspector, reservoirId, "坝面裂缝", "较大");
        String due = LocalDate.now().plusDays(2).toString();

        // 待处理 → 分派 → 处理中
        mockMvc.perform(post("/hazards/" + hazardId + "/assign")
                        .header("Authorization", "Bearer " + manager.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"assigneeId\":" + inspector.id() + ",\"dueDate\":\"" + due + "\",\"priority\":\"紧急\"}"))
                .andExpect(status().isOk());
        HazardPO assigned = hazardMapper.selectById(hazardId);
        assertEquals("处理中", assigned.getProcessStatus());
        assertEquals(inspector.id(), assigned.getAssigneeId());
        assertEquals("紧急", assigned.getPriority());
        assertNotNull(assigned.getAssignTime());

        // 非责任人不能提交
        mockMvc.perform(post("/hazards/" + hazardId + "/submit")
                        .header("Authorization", "Bearer " + otherInspector.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"result\":\"别人提交\"}"))
                .andExpect(status().isForbidden());

        // 责任人提交 → 待复核
        mockMvc.perform(post("/hazards/" + hazardId + "/submit")
                        .header("Authorization", "Bearer " + inspector.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"result\":\"裂缝已封闭\"}"))
                .andExpect(status().isOk());
        HazardPO submitted = hazardMapper.selectById(hazardId);
        assertEquals("待复核", submitted.getProcessStatus());
        assertNotNull(submitted.getSubmitTime());

        // 复核退回 → 处理中，提交时间清空
        mockMvc.perform(post("/hazards/" + hazardId + "/recheck")
                        .header("Authorization", "Bearer " + manager.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"passed\":false,\"result\":\"照片不清晰，重新处理\"}"))
                .andExpect(status().isOk());
        HazardPO returned = hazardMapper.selectById(hazardId);
        assertEquals("处理中", returned.getProcessStatus());
        assertNull(returned.getSubmitTime());
        assertEquals(Boolean.FALSE, returned.getRecheckPassed());

        // 再次提交 → 复核通过 → 已处理
        mockMvc.perform(post("/hazards/" + hazardId + "/submit")
                        .header("Authorization", "Bearer " + inspector.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"result\":\"补拍照片并重新封闭\"}"))
                .andExpect(status().isOk());
        mockMvc.perform(post("/hazards/" + hazardId + "/recheck")
                        .header("Authorization", "Bearer " + manager.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"passed\":true,\"result\":\"复核通过\"}"))
                .andExpect(status().isOk());
        HazardPO processed = hazardMapper.selectById(hazardId);
        assertEquals("已处理", processed.getProcessStatus());
        assertEquals(Boolean.TRUE, processed.getRecheckPassed());
        assertNotNull(processed.getHandleTime());

        // 终态不可再操作
        mockMvc.perform(post("/hazards/" + hazardId + "/recheck")
                        .header("Authorization", "Bearer " + manager.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"passed\":true,\"result\":\"再复核\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value(409));
    }

    @Test
    void shouldCompleteHazardDirectlyAndValidateLevel() throws Exception {
        Actor manager = createUser("s4hzdmgr", 2L);
        Long reservoirId = createReservoir("隐患直通水库");
        mockMvc.perform(post("/hazards").header("Authorization", "Bearer " + manager.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reservoirId\":" + reservoirId + ",\"hazardTitle\":\"白蚁活动\",\"reporterId\":999999}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.hazardLevel").value("一般"))
                .andExpect(jsonPath("$.data.processStatus").value("待处理"))
                .andReturn();
        Long hazardId = hazardMapper.selectList(null).stream()
                .filter(record -> reservoirId.equals(record.getReservoirId()))
                .findFirst().orElseThrow().getId();
        assertEquals(manager.id(), hazardMapper.selectById(hazardId).getReporterId());

        mockMvc.perform(put("/hazards/" + hazardId + "/process").header("Authorization", "Bearer " + manager.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"result\":\"已安排防治\"}"))
                .andExpect(status().isOk());
        assertEquals("已处理", hazardMapper.selectById(hazardId).getProcessStatus());

        mockMvc.perform(post("/hazards").header("Authorization", "Bearer " + manager.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reservoirId\":" + reservoirId + ",\"hazardTitle\":\"错误等级\",\"hazardLevel\":\"特大\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("隐患等级只允许：一般、较大、重大"));
    }

    @Test
    void shouldLimitInspectorHazardScopeAndForbidProcess() throws Exception {
        Actor manager = createUser("s4hzsmgr", 2L);
        Actor inspectorA = createUser("s4hzsa", 3L);
        Actor inspectorB = createUser("s4hzsb", 3L);
        Long reservoirId = createReservoir("隐患范围水库");
        Long hazardA = createHazard(inspectorA, reservoirId, "溢洪道杂物", null);
        Long hazardB = createHazard(inspectorB, reservoirId, "栏杆锈蚀", "重大");

        mockMvc.perform(put("/hazards/" + hazardB + "/process").header("Authorization", "Bearer " + inspectorA.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"result\":\"越权处理\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(403));
        mockMvc.perform(put("/hazards/" + hazardB + "/process").header("Authorization", "Bearer " + manager.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"result\":\"已除锈刷漆\"}"))
                .andExpect(status().isOk());

        mockMvc.perform(get("/hazards").header("Authorization", "Bearer " + inspectorA.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(1))
                .andExpect(jsonPath("$.data.records[0].reporterId").value(inspectorA.id()));
        mockMvc.perform(get("/hazards/" + hazardB).header("Authorization", "Bearer " + inspectorA.token()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("隐患记录不存在"));
        mockMvc.perform(get("/hazards/" + hazardB).header("Authorization", "Bearer " + inspectorB.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.processStatus").value("已处理"));

        mockMvc.perform(get("/hazards").header("Authorization", "Bearer " + manager.token())
                        .param("hazardLevel", "重大"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(1))
                .andExpect(jsonPath("$.data.records[0].hazardTitle").value("栏杆锈蚀"));
        mockMvc.perform(get("/hazards").header("Authorization", "Bearer " + manager.token())
                        .param("processStatus", "已处理"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(1));
    }
}
