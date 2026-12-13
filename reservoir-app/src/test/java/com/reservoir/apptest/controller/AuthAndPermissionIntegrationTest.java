package com.reservoir.apptest.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.reservoir.infrastructure.dao.po.InspectionPO;
import com.reservoir.infrastructure.dao.po.ReservoirPO;
import com.reservoir.infrastructure.dao.po.SysUserPO;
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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 认证与权限集成测试：401/403/登录流程、三种角色允许与拒绝路径、身份绑定。
 * 测试数据全部运行时创建，事务自动回滚。
 *
 * @author kdoom
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class AuthAndPermissionIntegrationTest {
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
    InspectionMapper inspectionMapper;

    private Long createUser(String username, long roleId) {
        SysUserPO user = new SysUserPO();
        user.setUsername(username);
        user.setPasswordHash(PASSWORD_HASH);
        user.setRealName(username);
        user.setRoleId(roleId);
        user.setStatus(1);
        userMapper.insert(user);
        return user.getId();
    }

    private Long createReservoir(String name) {
        ReservoirPO reservoir = new ReservoirPO();
        reservoir.setReservoirName(name);
        reservoirMapper.insert(reservoir);
        return reservoir.getId();
    }

    private String login(String username) throws Exception {
        MvcResult result = mockMvc.perform(post("/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + username + "\",\"password\":\"123456\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();
        String token = objectMapper.readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data").path("token").asText();
        assertFalse(token.isBlank());
        return token;
    }

    @Test
    void shouldReturn401WhenNotLoggedIn() throws Exception {
        mockMvc.perform(get("/users"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(401))
                .andExpect(jsonPath("$.message").value("未登录或登录已过期"));
    }

    @Test
    void shouldReturn400WhenLoginParamBlank() throws Exception {
        mockMvc.perform(post("/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"\",\"password\":\"\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(400));
    }

    @Test
    void shouldReturnUnified401OnWrongPassword() throws Exception {
        createUser("wrongpw", 2L);
        mockMvc.perform(post("/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"wrongpw\",\"password\":\"bad-pass\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(401))
                .andExpect(jsonPath("$.message").value("用户名或密码错误"));
    }

    @Test
    void shouldCompleteLoginMeLogoutFlow() throws Exception {
        createUser("flowuser", 2L);
        String token = login("flowuser");
        mockMvc.perform(get("/auth/me").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.username").value("flowuser"));
        mockMvc.perform(post("/auth/logout").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk());
        mockMvc.perform(get("/auth/me").header("Authorization", "Bearer " + token))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void shouldAllowAdminUserListWithoutPasswordHash() throws Exception {
        createUser("tadmin", 1L);
        String token = login("tadmin");
        MvcResult result = mockMvc.perform(get("/users").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andReturn();
        String body = result.getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertFalse(body.contains("passwordHash"));
        assertFalse(body.contains("password_hash"));
    }

    @Test
    void shouldReturn403ForManagerAndInspectorOnUserList() throws Exception {
        createUser("tmanager", 2L);
        String managerToken = login("tmanager");
        mockMvc.perform(get("/users").header("Authorization", "Bearer " + managerToken))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(403));

        createUser("tinspector", 3L);
        String inspectorToken = login("tinspector");
        mockMvc.perform(get("/users").header("Authorization", "Bearer " + inspectorToken))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(403));
    }

    @Test
    void shouldAllowInspectorReadButForbidWriteOnReservoir() throws Exception {
        createUser("rio", 3L);
        String token = login("rio");
        mockMvc.perform(get("/reservoirs").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk());
        mockMvc.perform(post("/reservoirs").header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reservoirName\":\"越权水库\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(403));
    }

    @Test
    void shouldAllowManagerWriteOnReservoir() throws Exception {
        createUser("rw", 2L);
        String token = login("rw");
        mockMvc.perform(post("/reservoirs").header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reservoirName\":\"管理员水库\",\"warningWaterLevel\":125,\"warningRainfall\":50}"))
                .andExpect(status().isOk());
    }

    @Test
    void shouldInvalidateTokenWhenUserDisabled() throws Exception {
        Long userId = createUser("todisable", 2L);
        String token = login("todisable");
        createUser("opadmin", 1L);
        String adminToken = login("opadmin");
        mockMvc.perform(put("/users/" + userId).header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"realName\":\"被禁用\",\"phone\":\"\",\"roleId\":2,\"status\":0}"))
                .andExpect(status().isOk());
        mockMvc.perform(get("/auth/me").header("Authorization", "Bearer " + token))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void shouldCreateUserWithDefaultPasswordThenLogin() throws Exception {
        createUser("cadmin", 1L);
        String adminToken = login("cadmin");
        MvcResult result = mockMvc.perform(post("/users").header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"newbie\",\"realName\":\"新用户\",\"phone\":\"13800000001\",\"roleId\":3}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").exists())
                .andReturn();
        JsonNode data = objectMapper.readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8)).path("data");
        assertNotNull(data.path("roleName").asText());
        login("newbie");
    }

    @Test
    void shouldRejectDuplicateUsernameWith409() throws Exception {
        createUser("dup", 3L);
        createUser("dupadmin", 1L);
        String adminToken = login("dupadmin");
        mockMvc.perform(post("/users").header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"dup\",\"realName\":\"重复账号\",\"roleId\":3}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value(409));
    }

    @Test
    void shouldBindInspectorToCurrentUserIgnoringRequestBody() throws Exception {
        Long inspectorId = createUser("bindinspector", 3L);
        Long otherId = createUser("bindother", 3L);
        Long reservoirId = createReservoir("绑定测试水库");
        String token = login("bindinspector");
        mockMvc.perform(post("/inspections").header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reservoirId\":" + reservoirId + ",\"inspectorId\":" + otherId
                                + ",\"inspectionContent\":\"测试\",\"inspectionResult\":\"正常\",\"status\":\"正常\"}"))
                .andExpect(status().isOk());
        InspectionPO saved = inspectionMapper.selectList(null).stream()
                .filter(record -> reservoirId.equals(record.getReservoirId()))
                .findFirst().orElseThrow();
        assertEquals(inspectorId, saved.getInspectorId());
    }

    @Test
    void shouldAllowManagerAndAdminToQueryEnabledUserOptionsButForbidInspector() throws Exception {
        createUser("opt_manager", 2L);
        createUser("opt_inspector", 3L);
        Long disabledId = createUser("opt_disabled", 3L);
        SysUserPO disabled = userMapper.selectById(disabledId);
        disabled.setStatus(0);
        userMapper.updateById(disabled);

        // MANAGER 允许拉取启用员工精简选项（不含停用账号、不含 phone/passwordHash）
        String managerToken = login("opt_manager");
        MvcResult result = mockMvc.perform(get("/users/options").header("Authorization", "Bearer " + managerToken))
                .andExpect(status().isOk())
                .andReturn();
        String body = result.getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertFalse(body.contains("opt_disabled"));
        assertFalse(body.contains("\"phone\""));
        assertFalse(body.contains("passwordHash"));
        JsonNode data = objectMapper.readTree(body).path("data");
        boolean foundInspector = false;
        for (JsonNode item : data) {
            if ("opt_inspector".equals(item.path("username").asText())) {
                foundInspector = true;
                assertEquals("INSPECTOR", item.path("roleCode").asText());
                assertNotNull(item.path("roleName").asText());
            }
        }
        assertEquals(true, foundInspector);

        // INSPECTOR 无权访问员工选项列表
        String inspectorToken = login("opt_inspector");
        mockMvc.perform(get("/users/options").header("Authorization", "Bearer " + inspectorToken))
                .andExpect(status().isForbidden());
    }
}
