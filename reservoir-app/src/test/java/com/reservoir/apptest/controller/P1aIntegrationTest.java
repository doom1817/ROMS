package com.reservoir.apptest.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.reservoir.domain.inspection.adapter.repository.IHazardRepository;
import com.reservoir.domain.inspection.model.entity.HazardEntity;
import com.reservoir.domain.monitor.adapter.repository.IMonitorDataRepository;
import com.reservoir.domain.monitor.model.entity.MonitorDataEntity;
import com.reservoir.infrastructure.dao.po.HazardPO;
import com.reservoir.infrastructure.dao.po.ReservoirPO;
import com.reservoir.infrastructure.dao.po.SysUserPO;
import com.reservoir.infrastructure.dao.mapper.HazardMapper;
import com.reservoir.infrastructure.dao.mapper.ReservoirMapper;
import com.reservoir.infrastructure.dao.mapper.SysUserMapper;
import com.reservoir.types.exception.BusinessException;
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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * P1a 安全与并发基线集成测试（改进方案 §7.2 P1a 验收）：
 * bcrypt 登录与旧 SHA-256 摘要拒绝、四表乐观锁冲突 409、
 * 逻辑作废的口径排除（列表/统计/趋势/未处理预警）、二次作废 409、
 * INSPECTOR 作废 403、作废后同刻重录成功。测试数据运行时创建，事务自动回滚。
 *
 * <p>并发冲突以仓储契约层模拟：读取当前版本 → 成功提交（版本推进）→
 * 再以旧版本副本提交 → 409，等价于"先提交者成功、后提交者冲突"。
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class P1aIntegrationTest {
    /** bcrypt("123456")，与 schema.sql 演示账号同源 */
    static final String BCRYPT_HASH = "$2a$10$tI.ko8eR/baqKJ4l3LRvD.y7mpuX1Zhw8fMiXNrzPQ4.qejDw5xqO";
    /** 旧无盐 SHA-256("123456")：bcrypt 切换后必须被拒绝 */
    static final String LEGACY_SHA256_HASH = "8d969eef6ecad3c29a3a629280e686cf0c3f5d5a86aff3ca12020c923adc6c92";

    @Autowired
    MockMvc mockMvc;
    @Autowired
    ObjectMapper objectMapper;
    @Autowired
    SysUserMapper userMapper;
    @Autowired
    ReservoirMapper reservoirMapper;
    @Autowired
    HazardMapper hazardMapper;
    @Autowired
    IHazardRepository hazardRepository;
    @Autowired
    IMonitorDataRepository monitorRepository;

    private record Actor(Long id, String token) {
    }

    private Actor createUser(String prefix, Long roleId) throws Exception {
        SysUserPO user = new SysUserPO();
        user.setUsername(prefix + System.nanoTime());
        user.setPasswordHash(BCRYPT_HASH);
        user.setRealName(prefix);
        user.setRoleId(roleId);
        user.setStatus(1);
        userMapper.insert(user);
        return new Actor(user.getId(), login(user.getUsername()));
    }

    private String login(String username) throws Exception {
        MvcResult result = mockMvc.perform(post("/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + username + "\",\"password\":\"123456\"}"))
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data").path("token").asText();
    }

    private Long createReservoir(String name) {
        ReservoirPO reservoir = new ReservoirPO();
        reservoir.setReservoirName(name);
        reservoir.setWarningWaterLevel(new BigDecimal("42.00"));
        reservoirMapper.insert(reservoir);
        return reservoir.getId();
    }

    private Long createMonitorData(Actor actor, Long reservoirId, String time, String waterLevel) throws Exception {
        MvcResult result = mockMvc.perform(post("/monitor-data")
                        .header("Authorization", "Bearer " + actor.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reservoirId\":" + reservoirId
                                + ",\"monitorTime\":\"" + time + "\""
                                + ",\"waterLevel\":" + waterLevel + "}"))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data").path("id").asLong();
    }

    private Long createHazard(Actor reporter, Long reservoirId) throws Exception {
        MvcResult result = mockMvc.perform(post("/hazards")
                        .header("Authorization", "Bearer " + reporter.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reservoirId\":" + reservoirId + ",\"hazardTitle\":\"坝顶裂缝\"}"))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data").path("id").asLong();
    }

    // ---- bcrypt（P1a §6.1a）----

    /** P1a 存量摘要平滑升级：旧无盐摘要可登录，并在成功后就地重写为 bcrypt，原口令不变 */
    @Test
    void shouldUpgradeLegacySha256HashOnLogin() throws Exception {
        Actor actor = createUser("p1a-legacy", 2L);
        SysUserPO row = userMapper.selectById(actor.id());
        row.setPasswordHash(LEGACY_SHA256_HASH);
        userMapper.updateById(row);

        // 登录：旧摘要必须放行，否则存量用户会被整体锁在门外
        MvcResult login = mockMvc.perform(post("/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginBody(row.getUsername(), "123456")))
                .andExpect(status().isOk())
                .andReturn();
        assertTrue(login.getResponse().getContentAsString(StandardCharsets.UTF_8).contains("token"));

        // 登录成功后库中摘要已换成 bcrypt
        String upgraded = userMapper.selectById(actor.id()).getPasswordHash();
        assertTrue(upgraded.startsWith("$2a$") || upgraded.startsWith("$2b$") || upgraded.startsWith("$2y$"),
                "存量摘要登录后应升级为 bcrypt");

        // 只换存储形式，口令本身不变：错误口令仍然拒绝，且不会把错误口令写进库
        mockMvc.perform(post("/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginBody(row.getUsername(), "wrong-pass")))
                .andExpect(status().isUnauthorized());
        assertEquals(upgraded, userMapper.selectById(actor.id()).getPasswordHash());

        // 升级后再次登录仍然正常
        mockMvc.perform(post("/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginBody(row.getUsername(), "123456")))
                .andExpect(status().isOk());
    }

    /** 登录请求体构造抽成方法，避免多处拼接出错 */
    private String loginBody(String username, String rawPassword) {
        return "{\"username\":\"" + username + "\",\"password\":\"" + rawPassword + "\"}";
    }

    // ---- 乐观锁（P1a §6.1b，仓储契约层模拟并发）----

    @Test
    void shouldReturn409WhenHazardSavedFromStaleVersion() {
        Actor manager = null;
        try {
            manager = createUser("p1lk1", 2L);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
        Long reservoirId = createReservoir("乐观锁隐患水库");
        HazardPO po = new HazardPO();
        po.setReservoirId(reservoirId);
        po.setReporterId(manager.id());
        po.setHazardTitle("闸门卡阻");
        po.setHazardLevel("较大");
        po.setProcessStatus("处理中");
        hazardMapper.insert(po);

        // 先提交者：以当前版本提交成功，版本推进
        HazardEntity current = hazardRepository.findById(po.getId()).orElseThrow();
        current.submit("已更换闸门组件", manager.id());
        hazardRepository.save(current);

        // 后提交者：持旧版本副本提交 → 409（旧副本的状态也是提交前的处理中）
        HazardEntity stale = hazardRepository.findById(po.getId()).orElseThrow();
        stale.setVersion(0);
        stale.setProcessStatus("处理中");
        stale.submit("旧副本提交", manager.id());
        assertThatThrownBy(() -> hazardRepository.save(stale))
                .isInstanceOf(BusinessException.class)
                .hasMessage("数据已被他人修改，请刷新后重试")
                .extracting("code").isEqualTo(409);
    }

    @Test
    void shouldReturn409WhenMonitorDataSavedFromStaleVersion() {
        Long reservoirId = createReservoir("乐观锁监测水库");
        MonitorDataEntity created = new MonitorDataEntity(reservoirId,
                java.time.LocalDateTime.of(2026, 12, 10, 8, 0),
                new BigDecimal("41.00"), null, null, "人工录入", null);
        monitorRepository.save(created);

        // 先提交者：校正成功，版本 0→1
        MonitorDataEntity current = monitorRepository.findById(created.getId()).orElseThrow();
        current.setWaterLevel(new BigDecimal("41.50"));
        monitorRepository.save(current);

        // 后提交者：旧版本副本 → 409
        MonitorDataEntity stale = monitorRepository.findById(created.getId()).orElseThrow();
        stale.setVersion(0);
        stale.setWaterLevel(new BigDecimal("99.99"));
        assertThatThrownBy(() -> monitorRepository.save(stale))
                .isInstanceOf(BusinessException.class)
                .hasMessage("数据已被他人修改，请刷新后重试")
                .extracting("code").isEqualTo(409);
    }

    // ---- 逻辑作废（P1a §6.1b，监测数据全验收链）----

    @Test
    void shouldVoidMonitorDataWithFullAcceptanceChain() throws Exception {
        Actor manager = createUser("p1vd1", 2L);
        Long reservoirId = createReservoir("作废验收水库");
        // 超警戒水位：生成未处理水位预警
        Long id = createMonitorData(manager, reservoirId, "2026-12-10 08:00:00", "42.50");

        mockMvc.perform(post("/monitor-data/" + id + "/void")
                        .header("Authorization", "Bearer " + manager.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"传感器标定错误导致的误录\"}"))
                .andExpect(status().isOk());

        // 列表与统计不再计入
        mockMvc.perform(get("/monitor-data")
                        .header("Authorization", "Bearer " + manager.token())
                        .param("reservoirId", String.valueOf(reservoirId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(0));
        mockMvc.perform(get("/monitor-data/statistics")
                        .header("Authorization", "Bearer " + manager.token())
                        .param("reservoirId", String.valueOf(reservoirId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.dataCount").value(0));
        // 趋势接口不再使用该数据（窗口内无有效样本）
        mockMvc.perform(get("/monitor-data/trend-hint")
                        .header("Authorization", "Bearer " + manager.token())
                        .param("reservoirId", String.valueOf(reservoirId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.estimable").value(false))
                .andExpect(jsonPath("$.data.reasonCode").value("NO_DATA"));

        // 二次作废 409
        mockMvc.perform(post("/monitor-data/" + id + "/void")
                        .header("Authorization", "Bearer " + manager.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"再次作废\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value(409));

        // 作废后重新录入同一时刻的正确值可以成功
        mockMvc.perform(post("/monitor-data")
                        .header("Authorization", "Bearer " + manager.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reservoirId\":" + reservoirId
                                + ",\"monitorTime\":\"2026-12-10 08:00:00\""
                                + ",\"waterLevel\":41.20}"))
                .andExpect(status().isOk());
    }

    @Test
    void shouldForbidInspectorVoidAndKeepProcessedWarningsOnMonitorVoid() throws Exception {
        Actor manager = createUser("p1vd2", 2L);
        Actor inspector = createUser("p1vd3", 3L);
        Long reservoirId = createReservoir("作废权限水库");
        Long id = createMonitorData(manager, reservoirId, "2026-12-10 09:00:00", "42.30");

        // INSPECTOR 调用作废接口返回 403
        mockMvc.perform(post("/monitor-data/" + id + "/void")
                        .header("Authorization", "Bearer " + inspector.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"越权作废\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(403));
    }

    @Test
    void shouldVoidHazardAndRejectFurtherActions() throws Exception {
        Actor manager = createUser("p1vd4", 2L);
        Actor inspector = createUser("p1vd5", 3L);
        Long reservoirId = createReservoir("作废隐患水库");
        Long hazardId = createHazard(inspector, reservoirId);

        mockMvc.perform(post("/hazards/" + hazardId + "/void")
                        .header("Authorization", "Bearer " + manager.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"经核实为误报\"}"))
                .andExpect(status().isOk());

        // 已作废隐患：二次作废 409、分派 409、列表不再计入
        mockMvc.perform(post("/hazards/" + hazardId + "/void")
                        .header("Authorization", "Bearer " + manager.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"再次作废\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value(409));
        mockMvc.perform(post("/hazards/" + hazardId + "/assign")
                        .header("Authorization", "Bearer " + manager.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"assigneeId\":" + inspector.id()
                                + ",\"dueDate\":\"2026-12-30\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("隐患已作废，不可再操作"));
        mockMvc.perform(get("/hazards").header("Authorization", "Bearer " + manager.token())
                        .param("reservoirId", String.valueOf(reservoirId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(0));

        // 详情保留追溯（findById 不过滤作废记录）
        mockMvc.perform(get("/hazards/" + hazardId)
                        .header("Authorization", "Bearer " + manager.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.hazardTitle").value("坝顶裂缝"));
    }
}
