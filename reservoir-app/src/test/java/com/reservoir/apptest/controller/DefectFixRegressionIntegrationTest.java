package com.reservoir.apptest.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.reservoir.application.service.AiFunctionExecutor;
import com.reservoir.domain.ai.model.valobj.AiFunctions;
import com.reservoir.domain.inspection.adapter.repository.IHazardRepository;
import com.reservoir.infrastructure.dao.mapper.EquipmentMapper;
import com.reservoir.infrastructure.dao.mapper.HazardMapper;
import com.reservoir.infrastructure.dao.mapper.ReservoirMapper;
import com.reservoir.infrastructure.dao.mapper.SysUserMapper;
import com.reservoir.infrastructure.dao.mapper.WarningMapper;
import com.reservoir.infrastructure.dao.po.EquipmentPO;
import com.reservoir.infrastructure.dao.po.HazardPO;
import com.reservoir.infrastructure.dao.po.ReservoirPO;
import com.reservoir.infrastructure.dao.po.SysUserPO;
import com.reservoir.infrastructure.dao.po.WarningPO;
import com.reservoir.types.common.RoleCodes;
import com.reservoir.types.context.LoginUser;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * V2.1 上篇缺陷修补（D-1 ~ D-5）端到端集成回归测试。
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class DefectFixRegressionIntegrationTest {

    private static final String BCRYPT_HASH =
            "$2a$10$tI.ko8eR/baqKJ4l3LRvD.y7mpuX1Zhw8fMiXNrzPQ4.qejDw5xqO";
    private static final DateTimeFormatter FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final byte[] PNG = Base64.getDecoder().decode(
            "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8BQDwAEhQGAhKmMIQAAAABJRU5ErkJggg==");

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
    @Autowired
    HazardMapper hazardMapper;
    @Autowired
    EquipmentMapper equipmentMapper;
    @Autowired
    IHazardRepository hazardRepository;
    @Autowired
    AiFunctionExecutor aiFunctionExecutor;

    private record Actor(Long id, String username, String token, String roleCode) {
        LoginUser toLoginUser() {
            return new LoginUser(id, username, username, roleCode);
        }
    }

    private Actor createUser(String prefix, long roleId, String roleCode) throws Exception {
        SysUserPO user = new SysUserPO();
        user.setUsername(prefix + System.nanoTime());
        user.setPasswordHash(BCRYPT_HASH);
        user.setRealName(prefix);
        user.setRoleId(roleId);
        user.setStatus(1);
        userMapper.insert(user);
        MvcResult res = mockMvc.perform(post("/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + user.getUsername() + "\",\"password\":\"123456\"}"))
                .andExpect(status().isOk())
                .andReturn();
        String token = objectMapper.readTree(res.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data").path("token").asText();
        return new Actor(user.getId(), user.getUsername(), token, roleCode);
    }

    private Long createReservoir(String name, String warningWaterLevel) {
        ReservoirPO r = new ReservoirPO();
        r.setReservoirName(name);
        r.setWarningWaterLevel(new BigDecimal(warningWaterLevel));
        reservoirMapper.insert(r);
        return r.getId();
    }

    private Long uploadPng(Actor actor) throws Exception {
        MvcResult res = mockMvc.perform(multipart("/files/upload")
                        .file(new MockMultipartFile("file", "pic.png", "image/png", PNG))
                        .header("Authorization", "Bearer " + actor.token()))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data").path("fileId").asLong();
    }

    // --- D-1: 低水位上涨不误报落库 + findLatestTime 忽略作废与空水位 ---

    @Test
    void d1_shouldNotPersistTrendWarningWhenForecastFarBelowThreshold() throws Exception {
        Actor manager = createUser("d1mgr", 2L, RoleCodes.MANAGER);
        Long reservoirId = createReservoir("D1低水位水库", "125.00");
        LocalDateTime end = LocalDateTime.of(2026, 12, 10, 12, 0);

        // 10 个小时点从 110.00 匀速涨至 110.45（+0.05 m/h），6h 外推 110.75 远低于 125.00
        for (int i = 0; i < 10; i++) {
            String time = FMT.format(end.minusHours(9 - i));
            String wl = String.format("%.2f", 110.00 + 0.05 * i);
            mockMvc.perform(post("/monitor-data")
                            .header("Authorization", "Bearer " + manager.token())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"reservoirId\":" + reservoirId + ",\"monitorTime\":\"" + time
                                    + "\",\"waterLevel\":" + wl + "}"))
                    .andExpect(status().isOk());
        }

        mockMvc.perform(get("/monitor-data/trend-hint")
                        .header("Authorization", "Bearer " + manager.token())
                        .param("reservoirId", String.valueOf(reservoirId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.estimable").value(true))
                .andExpect(jsonPath("$.data.riskLevel").value("NONE"));

        long persisted = warningMapper.selectCount(new LambdaQueryWrapper<WarningPO>()
                .eq(WarningPO::getReservoirId, reservoirId)
                .eq(WarningPO::getWarningType, "水位趋势提示"));
        assertThat(persisted).isZero();
    }

    @Test
    void d1_shouldIgnoreRainfallOnlyAndVoidedRowsForTrendWindowEnd() throws Exception {
        Actor manager = createUser("d1anc", 2L, RoleCodes.MANAGER);
        Long reservoirId = createReservoir("D1锚点水库", "42.00");
        LocalDateTime base = LocalDateTime.of(2026, 12, 8, 12, 0);

        for (int i = 0; i < 6; i++) {
            String time = FMT.format(base.minusHours(5 - i));
            String wl = String.format("%.2f", 41.00 + 0.12 * i);
            mockMvc.perform(post("/monitor-data")
                            .header("Authorization", "Bearer " + manager.token())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"reservoirId\":" + reservoirId + ",\"monitorTime\":\"" + time
                                    + "\",\"waterLevel\":" + wl + "}"))
                    .andExpect(status().isOk());
        }

        // 两天后录入一条仅含雨量（水位为空）的数据，再录入一条作废水位数据
        mockMvc.perform(post("/monitor-data")
                        .header("Authorization", "Bearer " + manager.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reservoirId\":" + reservoirId + ",\"monitorTime\":\""
                                + FMT.format(base.plusDays(2)) + "\",\"rainfall\":3.5}"))
                .andExpect(status().isOk());

        MvcResult voidTarget = mockMvc.perform(post("/monitor-data")
                        .header("Authorization", "Bearer " + manager.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reservoirId\":" + reservoirId + ",\"monitorTime\":\""
                                + FMT.format(base.plusDays(3)) + "\",\"waterLevel\":41.90}"))
                .andExpect(status().isOk())
                .andReturn();
        Long voidId = objectMapper.readTree(voidTarget.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data").path("id").asLong();
        mockMvc.perform(post("/monitor-data/" + voidId + "/void")
                        .header("Authorization", "Bearer " + manager.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"传感器漂移误录\"}"))
                .andExpect(status().isOk());

        // 趋势窗口右端应回落到 base（最新有效非空水位时刻），而非被空水位或作废记录拉偏导致 NO_DATA
        mockMvc.perform(get("/monitor-data/trend-hint")
                        .header("Authorization", "Bearer " + manager.token())
                        .param("reservoirId", String.valueOf(reservoirId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.estimable").value(true))
                .andExpect(jsonPath("$.data.sampleCount").value(6));
    }

    // --- D-2: AI 未闭环隐患真实数据库查询排除“已处理” ---

    @Test
    @SuppressWarnings("unchecked")
    void d2_shouldExcludeClosedHazardsInOpenQueriesAndAiExecutor() throws Exception {
        Actor manager = createUser("d2mgr", 2L, RoleCodes.MANAGER);
        Actor inspectorA = createUser("d2insA", 3L, RoleCodes.INSPECTOR);
        Actor inspectorB = createUser("d2insB", 3L, RoleCodes.INSPECTOR);
        Long reservoirId = createReservoir("D2隐患口径水库", "50.00");

        // 1 条 inspectorA 未闭环 + 1 条 inspectorA 已处理 + 1 条 inspectorB 未闭环
        insertHazard(reservoirId, inspectorA.id(), "待处理", "未闭环A");
        insertHazard(reservoirId, inspectorA.id(), "已处理", "已闭环A");
        insertHazard(reservoirId, inspectorB.id(), "处理中", "未闭环B");

        assertThat(hazardRepository.countOpen(reservoirId, manager.id(), false)).isEqualTo(2L);
        assertThat(hazardRepository.countOpen(reservoirId, inspectorA.id(), true)).isEqualTo(1L);

        Map<String, Object> overviewMgr = (Map<String, Object>) aiFunctionExecutor.execute(
                AiFunctions.RESERVOIR_OVERVIEW, reservoirId, manager.toLoginUser(), Map.of());
        assertThat(overviewMgr.get("未闭环隐患数")).isEqualTo(2L);

        Map<String, Object> openInsA = (Map<String, Object>) aiFunctionExecutor.execute(
                AiFunctions.OPEN_HAZARDS, reservoirId, inspectorA.toLoginUser(), Map.of("limit", 10));
        assertThat(openInsA.get("未闭环总数")).isEqualTo(1L);
        List<Map<String, Object>> rows = (List<Map<String, Object>>) openInsA.get("数据");
        assertThat(rows).hasSize(1);
        assertThat(rows.get(0).get("隐患标题")).isEqualTo("未闭环A");
    }

    private void insertHazard(Long reservoirId, Long reporterId, String status, String title) {
        HazardPO h = new HazardPO();
        h.setReservoirId(reservoirId);
        h.setReporterId(reporterId);
        h.setHazardTitle(title);
        h.setHazardLevel("一般");
        h.setPriority("一般");
        h.setProcessStatus(status);
        h.setReportTime(LocalDateTime.now());
        h.setVersion(0);
        h.setVoided(false);
        hazardMapper.insert(h);
    }

    // --- D-3: 附件编辑保留 4 张旧图不报 400 + 权限与数据范围校验 ---

    @Test
    void d3_shouldAllowKeepingFourAttachmentsOnEditAndEnforceFilePermissions() throws Exception {
        Actor manager = createUser("d3mgr", 2L, RoleCodes.MANAGER);
        Actor inspectorA = createUser("d3insA", 3L, RoleCodes.INSPECTOR);
        Actor inspectorB = createUser("d3insB", 3L, RoleCodes.INSPECTOR);
        Long reservoirId = createReservoir("D3附件水库", "50.00");

        // 1) 保留 4 张旧图编辑巡检记录，不应再触发 4+4>6 报错
        List<Long> fourIds = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            fourIds.add(uploadPng(inspectorA));
        }
        String idsJson = fourIds.toString();
        MvcResult createdIns = mockMvc.perform(post("/inspections")
                        .header("Authorization", "Bearer " + inspectorA.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reservoirId\":" + reservoirId + ",\"inspectionContent\":\"四图巡检\","
                                + "\"status\":\"正常\",\"attachmentIds\":" + idsJson + "}"))
                .andExpect(status().isOk())
                .andReturn();
        Long inspectionId = objectMapper.readTree(createdIns.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data").path("id").asLong();

        mockMvc.perform(put("/inspections/" + inspectionId)
                        .header("Authorization", "Bearer " + inspectorA.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reservoirId\":" + reservoirId + ",\"inspectionContent\":\"保留四图更新\","
                                + "\"status\":\"正常\",\"attachmentIds\":" + idsJson + "}"))
                .andExpect(status().isOk());

        // 2) INSPECTOR B 越权查看/改说明 INSPECTOR A 的巡检附件被拦截
        mockMvc.perform(get("/files")
                        .header("Authorization", "Bearer " + inspectorB.token())
                        .param("targetType", "INSPECTION")
                        .param("targetId", String.valueOf(inspectionId)))
                .andExpect(status().isNotFound());
        mockMvc.perform(put("/files/" + fourIds.get(0) + "/caption")
                        .header("Authorization", "Bearer " + inspectorB.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"caption\":\"越权篡改\"}"))
                .andExpect(status().isForbidden());

        // 3) INSPECTOR B 不能删 INSPECTOR A 的 PENDING 孤儿附件
        Long pendingOfA = uploadPng(inspectorA);
        mockMvc.perform(delete("/files/" + pendingOfA)
                        .header("Authorization", "Bearer " + inspectorB.token()))
                .andExpect(status().isForbidden());

        // 4) 设备附件对 INSPECTOR 可读（与设备详情权限一致），但不可改说明
        EquipmentPO eq = new EquipmentPO();
        eq.setReservoirId(reservoirId);
        eq.setEquipmentName("闸门启闭机");
        eq.setStatus("正常");
        equipmentMapper.insert(eq);
        Long eqFileId = uploadPng(manager);
        mockMvc.perform(put("/equipment/" + eq.getId())
                        .header("Authorization", "Bearer " + manager.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reservoirId\":" + reservoirId + ",\"equipmentName\":\"闸门启闭机\","
                                + "\"status\":\"正常\",\"attachmentIds\":[" + eqFileId + "]}"))
                .andExpect(status().isOk());

        mockMvc.perform(get("/files")
                        .header("Authorization", "Bearer " + inspectorA.token())
                        .param("targetType", "EQUIPMENT")
                        .param("targetId", String.valueOf(eq.getId())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1));

        mockMvc.perform(put("/files/" + eqFileId + "/caption")
                        .header("Authorization", "Bearer " + inspectorA.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"caption\":\"巡检员试图改设备图说明\"}"))
                .andExpect(status().isForbidden());
    }

    // --- D-4: 改角色立即吊销旧 Token + 删除关联预警/责任人用户返回 409 ---

    @Test
    void d4_shouldRevokeTokenOnRoleChangeAndRejectDeleteWhenReferencedByWarningOrAssignee() throws Exception {
        Actor admin = createUser("d4adm", 1L, RoleCodes.ADMIN);
        Actor manager = createUser("d4mgr", 2L, RoleCodes.MANAGER);
        Actor assignee = createUser("d4ass", 3L, RoleCodes.INSPECTOR);
        Long reservoirId = createReservoir("D4权限水库", "50.00");

        // 1) 把 manager 角色降级为 INSPECTOR（roleId=3），其旧 Token 立即 401
        mockMvc.perform(put("/users/" + manager.id())
                        .header("Authorization", "Bearer " + admin.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"realName\":\"降级管理员\",\"phone\":\"13800009999\",\"roleId\":3,\"status\":1}"))
                .andExpect(status().isOk());

        mockMvc.perform(get("/auth/me")
                        .header("Authorization", "Bearer " + manager.token()))
                .andExpect(status().isUnauthorized());

        // 2) 用户仅作为预警 handler_id 被引用时，删除返回 409 而非 500
        WarningPO w = new WarningPO();
        w.setReservoirId(reservoirId);
        w.setWarningType("水位预警");
        w.setWarningLevel("严重");
        w.setProcessStatus("已处理");
        w.setHandlerId(manager.id());
        w.setProcessResult("已核查");
        w.setVersion(0);
        w.setVoided(false);
        warningMapper.insert(w);

        mockMvc.perform(delete("/users/" + manager.id())
                        .header("Authorization", "Bearer " + admin.token()))
                .andExpect(status().isConflict());

        // 3) 用户仅作为隐患 assignee_id 被引用时，删除返回 409 而非 500
        HazardPO h = new HazardPO();
        h.setReservoirId(reservoirId);
        h.setReporterId(admin.id());
        h.setAssigneeId(assignee.id());
        h.setHazardTitle("仅指派关联");
        h.setHazardLevel("一般");
        h.setPriority("一般");
        h.setProcessStatus("处理中");
        h.setReportTime(LocalDateTime.now());
        h.setVersion(0);
        h.setVoided(false);
        hazardMapper.insert(h);

        mockMvc.perform(delete("/users/" + assignee.id())
                        .header("Authorization", "Bearer " + admin.token()))
                .andExpect(status().isConflict());
    }

    // --- D-5: 端到端 HTTP 乐观锁 + submit 权限优先于版本校验 ---

    @Test
    void d5_shouldRejectStaleVersionViaHttpAndCheckPermissionBeforeVersionOnSubmit() throws Exception {
        Actor manager = createUser("d5mgr", 2L, RoleCodes.MANAGER);
        Actor assignee = createUser("d5ass", 3L, RoleCodes.INSPECTOR);
        Actor outsider = createUser("d5out", 3L, RoleCodes.INSPECTOR);
        Long reservoirId = createReservoir("D5并发水库", "50.00");

        // 创建隐患，读取初始 version=0
        MvcResult created = mockMvc.perform(post("/hazards")
                        .header("Authorization", "Bearer " + assignee.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reservoirId\":" + reservoirId + ",\"hazardTitle\":\"并发隐患\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.version").value(0))
                .andReturn();
        Long hazardId = objectMapper.readTree(created.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data").path("id").asLong();

        // 第一次分派（version=0）成功，版本推进至 1
        String due = LocalDate.now().plusDays(3).toString();
        mockMvc.perform(post("/hazards/" + hazardId + "/assign")
                        .header("Authorization", "Bearer " + manager.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"assigneeId\":" + assignee.id() + ",\"dueDate\":\"" + due
                                + "\",\"priority\":\"一般\",\"version\":0}"))
                .andExpect(status().isOk());

        // 再次用旧 version=0 分派，返回 409
        mockMvc.perform(post("/hazards/" + hazardId + "/assign")
                        .header("Authorization", "Bearer " + manager.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"assigneeId\":" + assignee.id() + ",\"dueDate\":\"" + due
                                + "\",\"priority\":\"紧急\",\"version\":0}"))
                .andExpect(status().isConflict());

        // 非责任人传旧 version=0 提交处理，应先返回 403（不通过 409 泄露版本号）
        mockMvc.perform(post("/hazards/" + hazardId + "/submit")
                        .header("Authorization", "Bearer " + outsider.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"result\":\"越权提交\",\"version\":0}"))
                .andExpect(status().isForbidden());

        // 责任人传正确 version=1 提交处理成功
        mockMvc.perform(post("/hazards/" + hazardId + "/submit")
                        .header("Authorization", "Bearer " + assignee.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"result\":\"已加固处理\",\"version\":1}"))
                .andExpect(status().isOk());
    }
}
