package com.reservoir.apptest.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.reservoir.infrastructure.dao.mapper.MonitorDataMapper;
import com.reservoir.infrastructure.dao.mapper.ReservoirMapper;
import com.reservoir.infrastructure.dao.mapper.SysUserMapper;
import com.reservoir.infrastructure.dao.mapper.SysUserTokenMapper;
import com.reservoir.infrastructure.dao.po.MonitorDataPO;
import com.reservoir.infrastructure.dao.po.ReservoirPO;
import com.reservoir.infrastructure.dao.po.SysUserPO;
import com.reservoir.infrastructure.dao.po.SysUserTokenPO;
import com.reservoir.infrastructure.token.TokenService;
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
import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 安全性与查询加固集成测试：
 * 1. Token 持久化到 sys_user_token（模拟重启后新 TokenService 仍可识别，且按用户撤销即时生效）；
 * 2. 登录防暴力破解（连续失败 5 次返回 429 临时锁定，管理员重置密码后立即可登录）；
 * 3. GET /inspections/by-zone 按工程分区单次查询（含 INSPECTOR 隔离与非法分区 400）；
 * 4. GET /statistics/trend 省略起止时间返回全时段最新序列及 truncated/totalCount。
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class SecurityAndQueryHardeningIntegrationTest {

    static final String PASSWORD_HASH = "$2a$10$tI.ko8eR/baqKJ4l3LRvD.y7mpuX1Zhw8fMiXNrzPQ4.qejDw5xqO";

    @Autowired
    MockMvc mockMvc;
    @Autowired
    ObjectMapper objectMapper;
    @Autowired
    SysUserMapper userMapper;
    @Autowired
    SysUserTokenMapper tokenMapper;
    @Autowired
    ReservoirMapper reservoirMapper;
    @Autowired
    MonitorDataMapper monitorMapper;

    private SysUserPO createUser(String prefix, long roleId) {
        SysUserPO u = new SysUserPO();
        u.setUsername(prefix + System.nanoTime());
        u.setPasswordHash(PASSWORD_HASH);
        u.setRealName(prefix);
        u.setRoleId(roleId);
        u.setStatus(1);
        userMapper.insert(u);
        return u;
    }

    private String login(String username, String password) throws Exception {
        MvcResult result = mockMvc.perform(post("/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + username + "\",\"password\":\"" + password + "\"}"))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data").path("token").asText();
    }

    @Test
    void shouldPersistTokensInDatabaseAndSurviveServiceRestart() throws Exception {
        SysUserPO user = createUser("persist_u", 2L);
        String token = login(user.getUsername(), "123456");

        // 校验已写入 sys_user_token 表
        SysUserTokenPO row = tokenMapper.selectById(token);
        assertNotNull(row);
        assertEquals(user.getId(), row.getUserId());

        // 用全新的 TokenService 实例模拟进程重启后重新加载
        TokenService restartedService = new TokenService(tokenMapper);
        LoginUser restored = restartedService.getUser(token);
        assertNotNull(restored);
        assertEquals(user.getUsername(), restored.username());

        // 按用户撤销应同步清库
        restartedService.removeByUserId(user.getId());
        assertNull(restartedService.getUser(token));
        assertNull(tokenMapper.selectById(token));
    }

    @Test
    void shouldLockAccountAfterFiveFailedLoginsAndUnlockOnPasswordReset() throws Exception {
        SysUserPO admin = createUser("lock_adm", 1L);
        SysUserPO target = createUser("lock_u", 3L);
        String adminToken = login(admin.getUsername(), "123456");

        // 前 4 次错误密码返回 401
        for (int i = 0; i < 4; i++) {
            mockMvc.perform(post("/auth/login")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"username\":\"" + target.getUsername() + "\",\"password\":\"wrong\"}"))
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.code").value(401));
        }
        // 第 5 次错误密码触发锁定返回 429
        mockMvc.perform(post("/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + target.getUsername() + "\",\"password\":\"wrong\"}"))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value(429));

        // 锁定期内即使输入正确密码仍被 429 拦截
        mockMvc.perform(post("/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + target.getUsername() + "\",\"password\":\"123456\"}"))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value(429));

        // 管理员重置密码后自动解除锁定，新密码可直接登录
        mockMvc.perform(put("/users/" + target.getId() + "/password")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"newPassword\":\"654321\"}"))
                .andExpect(status().isOk());

        String newToken = login(target.getUsername(), "654321");
        assertNotNull(newToken);
    }

    @Test
    void shouldQueryInspectionsByZoneInSingleRequestWithRoleIsolation() throws Exception {
        SysUserPO manager = createUser("zone_mgr", 2L);
        SysUserPO inspA = createUser("zone_ia", 3L);
        SysUserPO inspB = createUser("zone_ib", 3L);
        String mgrToken = login(manager.getUsername(), "123456");
        String tokenA = login(inspA.getUsername(), "123456");
        String tokenB = login(inspB.getUsername(), "123456");

        ReservoirPO r = new ReservoirPO();
        r.setReservoirName("分区查询测试库");
        reservoirMapper.insert(r);

        String bodyA = """
                {
                  "reservoirId": %d,
                  "inspectionContent": "A 巡检",
                  "items": [
                    {"itemType": "坝体坝坡", "result": "异常", "location": "主坝背水坡", "description": "发现渗水"},
                    {"itemType": "泄水建筑物", "result": "正常", "location": "溢洪道", "description": ""}
                  ]
                }
                """.formatted(r.getId());
        String bodyB = """
                {
                  "reservoirId": %d,
                  "inspectionContent": "B 巡检",
                  "items": [
                    {"itemType": "坝体坝坡", "result": "正常", "location": "副坝", "description": ""}
                  ]
                }
                """.formatted(r.getId());

        mockMvc.perform(post("/inspections").header("Authorization", "Bearer " + tokenA)
                        .contentType(MediaType.APPLICATION_JSON).content(bodyA))
                .andExpect(status().isOk());
        mockMvc.perform(post("/inspections").header("Authorization", "Bearer " + tokenB)
                        .contentType(MediaType.APPLICATION_JSON).content(bodyB))
                .andExpect(status().isOk());

        // 管理员按「坝体坝坡」一次拿到两条记录，且只携带该分区检查项
        MvcResult mgrRes = mockMvc.perform(get("/inspections/by-zone")
                        .header("Authorization", "Bearer " + mgrToken)
                        .param("reservoirId", String.valueOf(r.getId()))
                        .param("itemType", "坝体坝坡"))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode mgrList = objectMapper.readTree(mgrRes.getResponse().getContentAsString(StandardCharsets.UTF_8)).path("data");
        assertEquals(2, mgrList.size());
        assertEquals(1, mgrList.get(0).path("items").size());
        assertEquals("坝体坝坡", mgrList.get(0).path("items").get(0).path("itemType").asText());

        // 巡检员 A 只能看到本人的 1 条
        mockMvc.perform(get("/inspections/by-zone")
                        .header("Authorization", "Bearer " + tokenA)
                        .param("reservoirId", String.valueOf(r.getId()))
                        .param("itemType", "坝体坝坡"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1));

        // 非法分区返回 400
        mockMvc.perform(get("/inspections/by-zone")
                        .header("Authorization", "Bearer " + mgrToken)
                        .param("reservoirId", String.valueOf(r.getId()))
                        .param("itemType", "不存在分区"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void shouldSupportFullRangeTrendWithoutHardcodedStartTime() throws Exception {
        SysUserPO manager = createUser("tr_full_mgr", 2L);
        String token = login(manager.getUsername(), "123456");

        ReservoirPO r = new ReservoirPO();
        r.setReservoirName("全时段趋势库");
        reservoirMapper.insert(r);

        LocalDateTime t1 = LocalDateTime.of(2026, 9, 10, 8, 0);
        LocalDateTime t2 = LocalDateTime.of(2026, 9, 11, 8, 0);
        for (Object[] pair : new Object[][]{{t2, "120.50"}, {t1, "119.80"}}) {
            MonitorDataPO po = new MonitorDataPO();
            po.setReservoirId(r.getId());
            po.setMonitorTime((LocalDateTime) pair[0]);
            po.setWaterLevel(new BigDecimal((String) pair[1]));
            monitorMapper.insert(po);
        }

        // 省略 startTime 与 endTime：按时间升序返回全部数据，truncated=false, totalCount=2
        mockMvc.perform(get("/statistics/trend")
                        .header("Authorization", "Bearer " + token)
                        .param("reservoirId", String.valueOf(r.getId())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.points.length()").value(2))
                .andExpect(jsonPath("$.data.points[0].waterLevel").value(119.8))
                .andExpect(jsonPath("$.data.points[1].waterLevel").value(120.5))
                .andExpect(jsonPath("$.data.truncated").value(false))
                .andExpect(jsonPath("$.data.totalCount").value(2));
    }
}
