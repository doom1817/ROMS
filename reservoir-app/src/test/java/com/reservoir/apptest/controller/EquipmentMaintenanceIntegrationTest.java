package com.reservoir.apptest.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.reservoir.infrastructure.dao.po.EquipmentPO;
import com.reservoir.infrastructure.dao.po.MaintenancePO;
import com.reservoir.infrastructure.dao.po.ReservoirPO;
import com.reservoir.infrastructure.dao.po.SysUserPO;
import com.reservoir.infrastructure.dao.mapper.EquipmentMapper;
import com.reservoir.infrastructure.dao.mapper.MaintenanceMapper;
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
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 设备维修记录集成测试：分页与归属校验、必填与范围校验、权限矩阵、
 * 最近维护日期联动、设备存在维修记录时禁止删除（409）。
 * 测试数据运行时创建，事务自动回滚。
 *
 * @author kdoom
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class EquipmentMaintenanceIntegrationTest {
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
    EquipmentMapper equipmentMapper;
    @Autowired
    MaintenanceMapper maintenanceMapper;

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

    private Long createEquipment(Long reservoirId, String name) {
        EquipmentPO equipment = new EquipmentPO();
        equipment.setReservoirId(reservoirId);
        equipment.setEquipmentName(name);
        equipment.setStatus("正常");
        equipmentMapper.insert(equipment);
        return equipment.getId();
    }

    private Long createMaintenance(Actor actor, Long equipmentId, String time, String content) throws Exception {
        String body = "{\"maintenanceContent\":\"" + content + "\""
                + (time == null ? "" : ",\"maintenanceTime\":\"" + time + "\"") + "}";
        MvcResult result = mockMvc.perform(post("/equipment/" + equipmentId + "/maintenances")
                        .header("Authorization", "Bearer " + actor.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data").path("id").asLong();
    }

    @Test
    void shouldRegisterMaintenanceAndSyncLastMaintenanceDate() throws Exception {
        Actor manager = createUser("mtmgr", 2L);
        Actor inspector = createUser("mtinsp", 3L);
        ReservoirPO reservoir = newReservoir("维修记录水库");
        reservoirMapper.insert(reservoir);
        Long equipmentId = createEquipment(reservoir.getId(), "维修测试闸门");
        assertNull(equipmentMapper.selectById(equipmentId).getLastMaintenanceDate());

        String body = "{\"maintenanceTime\":\"2026-09-17 10:00:00\",\"maintenanceContent\":\"更换启闭机齿轮\""
                + ",\"maintenancePerson\":\"外委张工\",\"maintenanceCost\":1500.00,\"remark\":\"试运行正常\"}";
        mockMvc.perform(post("/equipment/" + equipmentId + "/maintenances")
                        .header("Authorization", "Bearer " + manager.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.equipmentId").value(equipmentId))
                .andExpect(jsonPath("$.data.maintenanceContent").value("更换启闭机齿轮"))
                .andExpect(jsonPath("$.data.maintenancePerson").value("外委张工"))
                .andExpect(jsonPath("$.data.maintenanceCost").value(1500.0));
        // 登记后自动把设备的最近维护日期同步为本次维修日期
        assertEquals(LocalDate.of(2026, 9, 17), equipmentMapper.selectById(equipmentId).getLastMaintenanceDate());

        // 更早的维修记录不覆盖已有的更晚日期
        createMaintenance(manager, equipmentId, "2026-09-10 09:00:00", "更换润滑油");
        assertEquals(LocalDate.of(2026, 9, 17), equipmentMapper.selectById(equipmentId).getLastMaintenanceDate());

        // 巡检人员可查询维修记录，但不能登记
        mockMvc.perform(get("/equipment/" + equipmentId + "/maintenances")
                        .header("Authorization", "Bearer " + inspector.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(2))
                .andExpect(jsonPath("$.data.current").value(1))
                .andExpect(jsonPath("$.data.size").value(10))
                .andExpect(jsonPath("$.data.records[0].maintenanceTime").value("2026-09-17T10:00:00"));
        mockMvc.perform(post("/equipment/" + equipmentId + "/maintenances")
                        .header("Authorization", "Bearer " + inspector.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"maintenanceContent\":\"越权登记\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(403));
    }

    @Test
    void shouldValidateMaintenanceInputAndUnknownEquipment() throws Exception {
        Actor manager = createUser("mtvalmgr", 2L);
        ReservoirPO reservoir = newReservoir("维修校验水库");
        reservoirMapper.insert(reservoir);
        Long equipmentId = createEquipment(reservoir.getId(), "校验闸门");

        mockMvc.perform(post("/equipment/" + equipmentId + "/maintenances")
                        .header("Authorization", "Bearer " + manager.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"maintenanceContent\":\" \"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("maintenanceContent: 维修内容不能为空"));
        mockMvc.perform(post("/equipment/" + equipmentId + "/maintenances")
                        .header("Authorization", "Bearer " + manager.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"maintenanceContent\":\"检修\",\"maintenanceCost\":-1}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("maintenanceCost: 维修费用不能为负数"));
        mockMvc.perform(post("/equipment/" + equipmentId + "/maintenances")
                        .header("Authorization", "Bearer " + manager.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"maintenanceContent\":\"检修\",\"maintenanceTime\":\"2030-01-01 00:00:00\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("maintenanceTime: 维修时间不能晚于当前时间"));

        mockMvc.perform(get("/equipment/999999/maintenances").header("Authorization", "Bearer " + manager.token()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("设备不存在"));
        mockMvc.perform(post("/equipment/999999/maintenances")
                        .header("Authorization", "Bearer " + manager.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"maintenanceContent\":\"检修\"}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("设备不存在"));
    }

    @Test
    void shouldDefaultMaintenanceTimeAndPaginateInDescendingOrder() throws Exception {
        Actor manager = createUser("mtpgmgr", 2L);
        ReservoirPO reservoir = newReservoir("维修分页水库");
        reservoirMapper.insert(reservoir);
        Long equipmentId = createEquipment(reservoir.getId(), "分页闸门");
        createMaintenance(manager, equipmentId, "2026-09-15 08:00:00", "第一次检修");
        createMaintenance(manager, equipmentId, null, "第二次检修");
        createMaintenance(manager, equipmentId, "2026-09-16 08:00:00", "第三次检修");

        mockMvc.perform(get("/equipment/" + equipmentId + "/maintenances")
                        .header("Authorization", "Bearer " + manager.token())
                        .param("current", "1").param("size", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(3))
                .andExpect(jsonPath("$.data.size").value(2))
                .andExpect(jsonPath("$.data.records.length()").value(2));
        // 不填维修时间默认当前时间，应排在最前
        mockMvc.perform(get("/equipment/" + equipmentId + "/maintenances")
                        .header("Authorization", "Bearer " + manager.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.records[0].maintenanceContent").value("第二次检修"))
                .andExpect(jsonPath("$.data.records[1].maintenanceContent").value("第三次检修"))
                .andExpect(jsonPath("$.data.records[2].maintenanceContent").value("第一次检修"));
        assertNotNull(maintenanceMapper.selectList(null).stream()
                .filter(record -> equipmentId.equals(record.getEquipmentId()))
                .findFirst().orElseThrow().getCreateTime());
    }

    @Test
    void shouldRejectDeletingRecordOfAnotherEquipmentAndEquipmentWithRecords() throws Exception {
        Actor manager = createUser("mtdelmgr", 2L);
        ReservoirPO reservoir = newReservoir("维修删除水库");
        reservoirMapper.insert(reservoir);
        Long gateId = createEquipment(reservoir.getId(), "删除测试闸门");
        Long pumpId = createEquipment(reservoir.getId(), "删除测试水泵");
        Long gateRecordId = createMaintenance(manager, gateId, "2026-09-16 08:00:00", "闸门检修");

        // 用泵站路径删除闸门的记录：归属不符，按不存在处理
        mockMvc.perform(delete("/equipment/" + pumpId + "/maintenances/" + gateRecordId)
                        .header("Authorization", "Bearer " + manager.token()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("维修记录不存在"));
        // 有维修记录时禁止删除设备
        mockMvc.perform(delete("/equipment/" + gateId).header("Authorization", "Bearer " + manager.token()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value(409))
                .andExpect(jsonPath("$.message").value("该设备存在维修记录，无法删除"));
        // 删除记录后设备可删除
        mockMvc.perform(delete("/equipment/" + gateId + "/maintenances/" + gateRecordId)
                        .header("Authorization", "Bearer " + manager.token()))
                .andExpect(status().isOk());
        assertNull(maintenanceMapper.selectById(gateRecordId));
        mockMvc.perform(delete("/equipment/" + gateId + "/maintenances/" + gateRecordId)
                        .header("Authorization", "Bearer " + manager.token()))
                .andExpect(status().isNotFound());
        mockMvc.perform(delete("/equipment/" + gateId).header("Authorization", "Bearer " + manager.token()))
                .andExpect(status().isOk());
        mockMvc.perform(get("/equipment/" + gateId).header("Authorization", "Bearer " + manager.token()))
                .andExpect(status().isNotFound());
    }

    private ReservoirPO newReservoir(String name) {
        ReservoirPO reservoir = new ReservoirPO();
        reservoir.setReservoirName(name);
        return reservoir;
    }
}
