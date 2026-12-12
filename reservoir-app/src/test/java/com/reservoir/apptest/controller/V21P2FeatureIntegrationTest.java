package com.reservoir.apptest.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.reservoir.application.service.AiFunctionExecutor;
import com.reservoir.domain.ai.model.valobj.AiFunctions;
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
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * V2.1 下篇 P2 全量业务深化功能集成测试：
 * P2-1 巡检异常转隐患与来源溯源、P2-2 AI 周期报告真实窗口聚合与双新工具函数、
 * P2-3 角色驱动个人待办工作台、P2-4 保证水位二级阈值与持续越限冷却折叠。
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class V21P2FeatureIntegrationTest {

    private static final String BCRYPT_HASH =
            "$2a$10$tI.ko8eR/baqKJ4l3LRvD.y7mpuX1Zhw8fMiXNrzPQ4.qejDw5xqO";
    private static final DateTimeFormatter FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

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
    AiFunctionExecutor aiFunctionExecutor;

    private record Actor(Long id, String username, String token, String roleCode) {
        LoginUser toLoginUser() {
            return new LoginUser(id, username, username, roleCode);
        }
    }

    private Actor createUser(String prefix, long roleId, String roleCode) throws Exception {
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
        return new Actor(u.getId(), u.getUsername(), token, roleCode);
    }

    private Long createReservoir(String name, String normal, String warning, String guarantee) {
        ReservoirPO r = new ReservoirPO();
        r.setReservoirName(name);
        if (normal != null) r.setNormalWaterLevel(new BigDecimal(normal));
        if (warning != null) r.setWarningWaterLevel(new BigDecimal(warning));
        if (guarantee != null) r.setGuaranteeWaterLevel(new BigDecimal(guarantee));
        reservoirMapper.insert(r);
        return r.getId();
    }

    // --- P2-1: 巡检异常转隐患 + 来源溯源 ---

    @Test
    void p2_1_shouldTransferAbnormalInspectionToHazardAndRejectNormal() throws Exception {
        Actor inspectorA = createUser("p21insA", 3L, RoleCodes.INSPECTOR);
        Actor inspectorB = createUser("p21insB", 3L, RoleCodes.INSPECTOR);
        Long reservoirId = createReservoir("P21水库", "110.00", "125.00", null);

        // 1) 正常巡检不可转隐患
        MvcResult normalRes = mockMvc.perform(post("/inspections")
                        .header("Authorization", "Bearer " + inspectorA.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reservoirId\":" + reservoirId + ",\"status\":\"正常\",\"inspectionContent\":\"例行巡查\"}"))
                .andExpect(status().isOk())
                .andReturn();
        Long normalId = objectMapper.readTree(normalRes.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data").path("id").asLong();

        mockMvc.perform(post("/inspections/" + normalId + "/transfer-hazard")
                        .header("Authorization", "Bearer " + inspectorA.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest());

        // 2) 异常巡检一键转隐患，自动带出异常检查项的部位与说明，并记录 sourceType=INSPECTION & inspectionId
        MvcResult abnormalRes = mockMvc.perform(post("/inspections")
                        .header("Authorization", "Bearer " + inspectorA.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reservoirId\":" + reservoirId + ",\"inspectionResult\":\"需尽快灌浆处理\","
                                + "\"items\":[{\"itemType\":\"坝体坝坡\",\"result\":\"异常\",\"location\":\"左坝肩0+120\",\"description\":\"发现纵向裂缝\"}]}"))
                .andExpect(status().isOk())
                .andReturn();
        Long abnormalId = objectMapper.readTree(abnormalRes.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data").path("id").asLong();

        // 越权：inspectorB 不能转出 inspectorA 的巡检
        mockMvc.perform(post("/inspections/" + abnormalId + "/transfer-hazard")
                        .header("Authorization", "Bearer " + inspectorB.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isNotFound());

        MvcResult hazardRes = mockMvc.perform(post("/inspections/" + abnormalId + "/transfer-hazard")
                        .header("Authorization", "Bearer " + inspectorA.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.sourceType").value("INSPECTION"))
                .andExpect(jsonPath("$.data.inspectionId").value(abnormalId))
                .andExpect(jsonPath("$.data.location").value("左坝肩0+120"))
                .andReturn();
        JsonNode hazardData = objectMapper.readTree(hazardRes.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data");
        assertThat(hazardData.path("hazardTitle").asText()).contains("坝体坝坡");
        assertThat(hazardData.path("hazardContent").asText()).contains("纵向裂缝").contains("灌浆处理");
    }

    // --- P2-2: AI 周期报告真实窗口聚合 + 巡检/设备问答函数 ---

    @Test
    @SuppressWarnings("unchecked")
    void p2_2_shouldAggregateRealWindowInAiReportsAndSupportInspectionEquipmentTools() throws Exception {
        Actor manager = createUser("p22mgr", 2L, RoleCodes.MANAGER);
        Actor inspectorA = createUser("p22insA", 3L, RoleCodes.INSPECTOR);
        Actor inspectorB = createUser("p22insB", 3L, RoleCodes.INSPECTOR);
        Long reservoirId = createReservoir("P22分析水库", "110.00", "125.00", "130.00");

        LocalDateTime now = LocalDateTime.now();
        // 1 条 2 小时前的监测数据（在日报和月报窗口内）+ 1 条 10 天前的数据（仅在月报窗口内）
        mockMvc.perform(post("/monitor-data")
                        .header("Authorization", "Bearer " + manager.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reservoirId\":" + reservoirId + ",\"monitorTime\":\""
                                + FMT.format(now.minusHours(2)) + "\",\"waterLevel\":122.00,\"rainfall\":12.50}"))
                .andExpect(status().isOk());
        mockMvc.perform(post("/monitor-data")
                        .header("Authorization", "Bearer " + manager.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reservoirId\":" + reservoirId + ",\"monitorTime\":\""
                                + FMT.format(now.minusDays(10)) + "\",\"waterLevel\":110.00,\"rainfall\":30.00}"))
                .andExpect(status().isOk());

        // 1 台故障设备 + 1 台正常设备
        EquipmentPO eqFault = new EquipmentPO();
        eqFault.setReservoirId(reservoirId);
        eqFault.setEquipmentName("1号溢洪闸启闭机");
        eqFault.setEquipmentType("闸门");
        eqFault.setStatus("故障");
        equipmentMapper.insert(eqFault);

        EquipmentPO eqOk = new EquipmentPO();
        eqOk.setReservoirId(reservoirId);
        eqOk.setEquipmentName("雨量遥测站");
        eqOk.setEquipmentType("传感器");
        eqOk.setStatus("正常");
        equipmentMapper.insert(eqOk);

        // inspectorA 登记 1 条异常巡检，inspectorB 登记 1 条正常巡检
        mockMvc.perform(post("/inspections")
                        .header("Authorization", "Bearer " + inspectorA.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reservoirId\":" + reservoirId + ",\"status\":\"异常\",\"inspectionContent\":\"坝坡渗漏\"}"))
                .andExpect(status().isOk());
        mockMvc.perform(post("/inspections")
                        .header("Authorization", "Bearer " + inspectorB.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reservoirId\":" + reservoirId + ",\"status\":\"正常\",\"inspectionContent\":\"日常巡查\"}"))
                .andExpect(status().isOk());

        // 生成日报（近 1 天：仅计入 1 条监测数据）
        MvcResult dailyRes = mockMvc.perform(post("/ai/reports")
                        .header("Authorization", "Bearer " + manager.token())
                        .param("reservoirId", String.valueOf(reservoirId))
                        .param("reportType", "日报"))
                .andExpect(status().isOk())
                .andReturn();
        String dailyContent = objectMapper.readTree(dailyRes.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data").path("reportContent").asText();
        assertThat(dailyContent)
                .contains("近 1 天")
                .contains("监测数据 1 条")
                .contains("122.00")
                .contains("故障 1 台")
                .contains("异常 1 次");

        // 生成月报（近 30 天：计入全部 2 条监测数据）
        MvcResult monthlyRes = mockMvc.perform(post("/ai/reports")
                        .header("Authorization", "Bearer " + manager.token())
                        .param("reservoirId", String.valueOf(reservoirId))
                        .param("reportType", "月报"))
                .andExpect(status().isOk())
                .andReturn();
        String monthlyContent = objectMapper.readTree(monthlyRes.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data").path("reportContent").asText();
        assertThat(monthlyContent)
                .contains("近 30 天")
                .contains("监测数据 2 条")
                .contains("最低 110.00");

        // AI 新函数：RECENT_INSPECTIONS 对 INSPECTOR 按本人范围收敛
        Map<String, Object> insFactMgr = (Map<String, Object>) aiFunctionExecutor.execute(
                AiFunctions.RECENT_INSPECTIONS, reservoirId, manager.toLoginUser(), Map.of("limit", 10));
        assertThat(insFactMgr.get("巡检总数")).isEqualTo(2L);

        Map<String, Object> insFactA = (Map<String, Object>) aiFunctionExecutor.execute(
                AiFunctions.RECENT_INSPECTIONS, reservoirId, inspectorA.toLoginUser(), Map.of("limit", 10));
        assertThat(insFactA.get("巡检总数")).isEqualTo(1L);

        // AI 新函数：EQUIPMENT_STATUS 返回按状态统计与明细
        Map<String, Object> eqFact = (Map<String, Object>) aiFunctionExecutor.execute(
                AiFunctions.EQUIPMENT_STATUS, reservoirId, inspectorA.toLoginUser(), Map.of("limit", 10));
        assertThat(eqFact.get("设备总数")).isEqualTo(2L);
        Map<String, Long> byStatus = (Map<String, Long>) eqFact.get("按状态统计");
        assertThat(byStatus.get("故障")).isEqualTo(1L);
        assertThat(byStatus.get("正常")).isEqualTo(1L);
    }

    // --- P2-3: 角色驱动个人工作台待办聚合 ---

    @Test
    void p2_3_shouldReturnRoleSpecificWorkbenchTodos() throws Exception {
        Actor manager = createUser("p23mgr", 2L, RoleCodes.MANAGER);
        Actor inspector = createUser("p23ins", 3L, RoleCodes.INSPECTOR);
        Long reservoirId = createReservoir("P23工作台水库", "110.00", "125.00", null);

        // 造一条逾期且被复核退回的处理中隐患，指派给 inspector
        HazardPO returnedOverdue = new HazardPO();
        returnedOverdue.setReservoirId(reservoirId);
        returnedOverdue.setReporterId(inspector.id());
        returnedOverdue.setAssigneeId(inspector.id());
        returnedOverdue.setHazardTitle("退回逾期隐患");
        returnedOverdue.setHazardLevel("较大");
        returnedOverdue.setPriority("紧急");
        returnedOverdue.setProcessStatus("处理中");
        returnedOverdue.setDueDate(LocalDate.now().minusDays(1));
        returnedOverdue.setRecheckPassed(false);
        returnedOverdue.setRecheckResult("照片不清晰，请补充复测");
        returnedOverdue.setReportTime(LocalDateTime.now().minusDays(3));
        returnedOverdue.setVersion(0);
        returnedOverdue.setVoided(false);
        hazardMapper.insert(returnedOverdue);

        // 造一条待复核隐患
        HazardPO pendingReview = new HazardPO();
        pendingReview.setReservoirId(reservoirId);
        pendingReview.setReporterId(inspector.id());
        pendingReview.setAssigneeId(inspector.id());
        pendingReview.setHazardTitle("待复核隐患");
        pendingReview.setHazardLevel("一般");
        pendingReview.setPriority("一般");
        pendingReview.setProcessStatus("待复核");
        pendingReview.setReportTime(LocalDateTime.now());
        pendingReview.setVersion(0);
        pendingReview.setVoided(false);
        hazardMapper.insert(pendingReview);

        // 今日巡检 1 次
        mockMvc.perform(post("/inspections")
                        .header("Authorization", "Bearer " + inspector.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reservoirId\":" + reservoirId + ",\"status\":\"正常\",\"inspectionContent\":\"早班巡检\"}"))
                .andExpect(status().isOk());

        // MANAGER 视图：返回 managerSummary，inspectorSummary 为空
        MvcResult mgrRes = mockMvc.perform(get("/workbench/todos")
                        .header("Authorization", "Bearer " + manager.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.roleCode").value("MANAGER"))
                .andExpect(jsonPath("$.data.inspectorSummary").doesNotExist())
                .andReturn();
        JsonNode mgrSummary = objectMapper.readTree(mgrRes.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data").path("managerSummary");
        assertThat(mgrSummary.path("overdueHazardCount").asLong()).isGreaterThanOrEqualTo(1L);
        assertThat(mgrSummary.path("pendingRecheckHazardCount").asLong()).isGreaterThanOrEqualTo(1L);

        // INSPECTOR 视图：精准返回本人处理中、被退回、逾期与今日巡检数
        mockMvc.perform(get("/workbench/todos")
                        .header("Authorization", "Bearer " + inspector.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.roleCode").value("INSPECTOR"))
                .andExpect(jsonPath("$.data.managerSummary").doesNotExist())
                .andExpect(jsonPath("$.data.inspectorSummary.myProcessingHazardCount").value(1))
                .andExpect(jsonPath("$.data.inspectorSummary.myReturnedHazardCount").value(1))
                .andExpect(jsonPath("$.data.inspectorSummary.myDueSoonOrOverdueCount").value(1))
                .andExpect(jsonPath("$.data.inspectorSummary.myTodayInspectionCount").value(1))
                .andExpect(jsonPath("$.data.inspectorSummary.myAssignedHazards[0].overdue").value(true))
                .andExpect(jsonPath("$.data.inspectorSummary.myAssignedHazards[0].returned").value(true));
    }

    // --- P2-4: 保证水位二级阈值 + 持续越限冷却折叠 ---

    @Test
    void p2_4_shouldApplyTwoTierWaterLevelAndFoldSustainedExceedanceWithinCooldown() throws Exception {
        Actor admin = createUser("p24adm", 1L, RoleCodes.ADMIN);
        Actor manager = createUser("p24mgr", 2L, RoleCodes.MANAGER);

        // 1) 保证水位低于警戒水位 -> 400
        mockMvc.perform(post("/reservoirs")
                        .header("Authorization", "Bearer " + admin.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reservoirName\":\"非法保证水位水库\",\"normalWaterLevel\":120.00,"
                                + "\"warningWaterLevel\":125.00,\"guaranteeWaterLevel\":124.00}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("保证水位不能低于警戒水位"));

        // 2) 配置二级阈值：警戒 125.00（一般）、保证 130.00（严重）
        Long reservoirId = createReservoir("P24二级阈值水库", "120.00", "125.00", "130.00");
        LocalDateTime now = LocalDateTime.now();

        // 第一次超警戒（126.50 < 130.00）→ 新建 1 条“一般”水位预警，triggerCount=1
        mockMvc.perform(post("/monitor-data")
                        .header("Authorization", "Bearer " + manager.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reservoirId\":" + reservoirId + ",\"monitorTime\":\""
                                + FMT.format(now.minusHours(2)) + "\",\"waterLevel\":126.50}"))
                .andExpect(status().isOk());

        List<WarningPO> after1 = warningMapper.selectList(new LambdaQueryWrapper<WarningPO>()
                .eq(WarningPO::getReservoirId, reservoirId)
                .eq(WarningPO::getWarningType, "水位预警")
                .eq(WarningPO::getProcessStatus, "未处理"));
        assertThat(after1).hasSize(1);
        assertThat(after1.get(0).getWarningLevel()).isEqualTo("一般");
        assertThat(after1.get(0).getTriggerCount()).isEqualTo(1);

        // 第二次仍在警戒段继续上涨（128.00）→ 冷却窗口内折叠到同一条预警，triggerCount=2，峰值刷新为 128.00
        mockMvc.perform(post("/monitor-data")
                        .header("Authorization", "Bearer " + manager.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reservoirId\":" + reservoirId + ",\"monitorTime\":\""
                                + FMT.format(now.minusHours(1)) + "\",\"waterLevel\":128.00}"))
                .andExpect(status().isOk());

        List<WarningPO> after2 = warningMapper.selectList(new LambdaQueryWrapper<WarningPO>()
                .eq(WarningPO::getReservoirId, reservoirId)
                .eq(WarningPO::getWarningType, "水位预警")
                .eq(WarningPO::getProcessStatus, "未处理"));
        assertThat(after2).hasSize(1);
        assertThat(after2.get(0).getTriggerCount()).isEqualTo(2);
        assertThat(after2.get(0).getWarningValue()).isEqualByComparingTo("128.00");
        assertThat(after2.get(0).getWarningLevel()).isEqualTo("一般");

        // 第三次突破保证水位（131.20 ≥ 130.00）→ 仍保持 1 条未处理预警不刷屏，triggerCount=3，自动升级为“严重”
        mockMvc.perform(post("/monitor-data")
                        .header("Authorization", "Bearer " + manager.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reservoirId\":" + reservoirId + ",\"monitorTime\":\""
                                + FMT.format(now) + "\",\"waterLevel\":131.20}"))
                .andExpect(status().isOk());

        List<WarningPO> after3 = warningMapper.selectList(new LambdaQueryWrapper<WarningPO>()
                .eq(WarningPO::getReservoirId, reservoirId)
                .eq(WarningPO::getWarningType, "水位预警")
                .eq(WarningPO::getProcessStatus, "未处理"));
        assertThat(after3).hasSize(1);
        assertThat(after3.get(0).getTriggerCount()).isEqualTo(3);
        assertThat(after3.get(0).getWarningValue()).isEqualByComparingTo("131.20");
        assertThat(after3.get(0).getWarningLevel()).isEqualTo("严重");
        assertThat(after3.get(0).getWarningContent()).contains("保证水位");
    }
}
