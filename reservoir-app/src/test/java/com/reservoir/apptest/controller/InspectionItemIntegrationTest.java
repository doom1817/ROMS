package com.reservoir.apptest.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.reservoir.infrastructure.dao.mapper.InspectionItemMapper;
import com.reservoir.infrastructure.dao.mapper.InspectionMapper;
import com.reservoir.infrastructure.dao.mapper.ReservoirMapper;
import com.reservoir.infrastructure.dao.mapper.SysUserMapper;
import com.reservoir.infrastructure.dao.po.InspectionItemPO;
import com.reservoir.infrastructure.dao.po.InspectionPO;
import com.reservoir.infrastructure.dao.po.ReservoirPO;
import com.reservoir.infrastructure.dao.po.SysUserPO;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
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
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * P5 巡检检查清单集成测试：检查项随主记录整体替换、主状态由检查项推导、
 * 状态与检查项矛盾时拒绝、删除主记录时清理明细。
 *
 * <p>覆盖改进方案 §7.2 验收条目"巡检检查项有异常而主状态为正常时返回 400"。</p>
 *
 * @author kdoom
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class InspectionItemIntegrationTest {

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
    @Autowired
    InspectionItemMapper inspectionItemMapper;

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

    /** 构造一条检查项 JSON，location/description 允许为 null */
    private String item(String type, String result, String location, String description) {
        StringBuilder sb = new StringBuilder("{\"itemType\":\"").append(type)
                .append("\",\"result\":\"").append(result).append("\"");
        if (location != null) {
            sb.append(",\"location\":\"").append(location).append("\"");
        }
        if (description != null) {
            sb.append(",\"description\":\"").append(description).append("\"");
        }
        return sb.append("}").toString();
    }

    private Long createInspection(Actor actor, Long reservoirId, String extraJson) throws Exception {
        String body = "{\"reservoirId\":" + reservoirId + extraJson + "}";
        MvcResult result = mockMvc.perform(post("/inspections").header("Authorization", "Bearer " + actor.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data").path("id").asLong();
    }

    private List<InspectionItemPO> itemsOf(Long inspectionId) {
        return inspectionItemMapper.selectList(new LambdaQueryWrapper<InspectionItemPO>()
                .eq(InspectionItemPO::getInspectionId, inspectionId)
                .orderByAsc(InspectionItemPO::getId));
    }

    @Test
    void shouldPersistItemsAndDeriveNormalStatus() throws Exception {
        Actor manager = createUser("s5mgr", 2L);
        Long reservoirId = createReservoir("检查清单水库A");

        String items = ",\"items\":["
                + item("坝体坝坡", "正常", "大坝背水坡", "坝面无裂缝")
                + "," + item("泄水建筑物", "正常", "溢洪道", null)
                + "," + item("库岸边坡", "正常", null, null)
                + "," + item("周边排水通道", "正常", "坝脚排水沟", "排水通畅")
                + "]";
        Long id = createInspection(manager, reservoirId, items);

        // 未显式传 status 时按检查项推导为"正常"
        InspectionPO saved = inspectionMapper.selectById(id);
        assertEquals("正常", saved.getStatus());

        List<InspectionItemPO> rows = itemsOf(id);
        assertEquals(4, rows.size());
        assertEquals("坝体坝坡", rows.get(0).getItemType());
        assertEquals("大坝背水坡", rows.get(0).getLocation());
        // 未填的字段应落 NULL 而不是空串
        assertEquals(null, rows.get(2).getLocation());
        assertEquals(null, rows.get(1).getDescription());

        // 详情接口带回检查项明细
        mockMvc.perform(get("/inspections/" + id).header("Authorization", "Bearer " + manager.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items.length()").value(4))
                .andExpect(jsonPath("$.data.items[0].itemType").value("坝体坝坡"))
                .andExpect(jsonPath("$.data.items[0].result").value("正常"));
    }

    @Test
    void shouldDeriveAbnormalWhenAnyItemIsAbnormal() throws Exception {
        Actor manager = createUser("s5abn", 2L);
        Long reservoirId = createReservoir("检查清单水库B");

        String items = ",\"items\":["
                + item("坝体坝坡", "正常", null, null)
                + "," + item("泄水建筑物", "异常", "溢洪道闸门", "闸门启闭失灵")
                + "," + item("库岸边坡", "正常", null, null)
                + "]";
        Long id = createInspection(manager, reservoirId, items);

        assertEquals("异常", inspectionMapper.selectById(id).getStatus());
    }

    @Test
    void shouldDeriveUncheckedWhenNoAbnormalButUnchecked() throws Exception {
        Actor manager = createUser("s5unc", 2L);
        Long reservoirId = createReservoir("检查清单水库C");

        String items = ",\"items\":["
                + item("坝体坝坡", "正常", null, null)
                + "," + item("库岸边坡", "无法检查", "左岸陡坡", "雨后无法通行")
                + "]";
        Long id = createInspection(manager, reservoirId, items);

        // 有没看到的部位，整体不能算正常
        assertEquals("无法检查", inspectionMapper.selectById(id).getStatus());
    }

    @Test
    void shouldRejectAbnormalItemWithNormalStatus() throws Exception {
        Actor manager = createUser("s5con", 2L);
        Long reservoirId = createReservoir("检查清单水库D");

        String items = ",\"status\":\"正常\",\"items\":["
                + item("坝体坝坡", "正常", null, null)
                + "," + item("泄水建筑物", "异常", "溢洪道", "闸门无法开启")
                + "]";
        // 改进方案 §7.2 验收条目：检查项有异常而主状态为正常必须拒绝
        String body = "{\"reservoirId\":" + reservoirId + items + "}";
        mockMvc.perform(post("/inspections").header("Authorization", "Bearer " + manager.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(
                        "巡检状态与检查项不一致：按检查项应为「异常」，提交的是「正常」"));

        // 显式状态与推导一致时放行
        String consistent = "{\"reservoirId\":" + reservoirId
                + ",\"status\":\"异常\",\"items\":["
                + item("泄水建筑物", "异常", null, null) + "]}";
        mockMvc.perform(post("/inspections").header("Authorization", "Bearer " + manager.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(consistent))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("异常"));
    }

    @Test
    void shouldReplaceItemsOnUpdateInsteadOfAppending() throws Exception {
        Actor manager = createUser("s5upd", 2L);
        Long reservoirId = createReservoir("检查清单水库E");

        String first = ",\"items\":["
                + item("坝体坝坡", "正常", "旧部位", null)
                + "," + item("泄水建筑物", "正常", null, null)
                + "]";
        Long id = createInspection(manager, reservoirId, first);
        assertEquals(2, itemsOf(id).size());

        String second = "{\"reservoirId\":" + reservoirId + ",\"items\":["
                + item("坝体坝坡", "异常", "新部位", "发现裂缝")
                + "," + item("库岸边坡", "正常", null, null)
                + "," + item("周边排水通道", "正常", null, null)
                + "]}";
        mockMvc.perform(put("/inspections/" + id).header("Authorization", "Bearer " + manager.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(second))
                .andExpect(status().isOk())
                // 主状态随检查项变为异常
                .andExpect(jsonPath("$.data.status").value("异常"))
                .andExpect(jsonPath("$.data.items.length()").value(3));

        List<InspectionItemPO> rows = itemsOf(id);
        assertEquals(3, rows.size());
        assertEquals("新部位", rows.stream()
                .filter(r -> "坝体坝坡".equals(r.getItemType())).findFirst().orElseThrow().getLocation());
        // 旧的"泄水建筑物"应被整体替换掉，不残留
        assertFalse(rows.stream().anyMatch(r -> "泄水建筑物".equals(r.getItemType())));
        assertEquals("异常", inspectionMapper.selectById(id).getStatus());
    }

    @Test
    void shouldKeepItemsWhenUpdateOmitsThem() throws Exception {
        Actor manager = createUser("s5keep", 2L);
        Long reservoirId = createReservoir("检查清单水库F");

        Long id = createInspection(manager, reservoirId, ",\"items\":["
                + item("坝体坝坡", "正常", "原部位", null) + "]");
        assertEquals(1, itemsOf(id).size());

        // items 为 null 表示本次不改检查项，明细保留、状态沿用
        String body = "{\"reservoirId\":" + reservoirId + ",\"inspectionResult\":\"补充说明\"}";
        mockMvc.perform(put("/inspections/" + id).header("Authorization", "Bearer " + manager.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items.length()").value(1));

        assertEquals(1, itemsOf(id).size());
        assertEquals("原部位", itemsOf(id).get(0).getLocation());
        assertEquals("正常", inspectionMapper.selectById(id).getStatus());
    }

    @Test
    void shouldRejectInvalidItems() throws Exception {
        Actor manager = createUser("s5bad", 2L);
        Long reservoirId = createReservoir("检查清单水库G");
        String token = "Bearer " + manager.token();

        // 检查对象不在四类之内
        mockMvc.perform(post("/inspections").header("Authorization", token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reservoirId\":" + reservoirId + ",\"items\":["
                                + item("大坝整体", "正常", null, null) + "]}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(
                        "检查对象只允许：坝体坝坡、泄水建筑物、库岸边坡、周边排水通道，当前为「大坝整体」"));

        // 同一检查对象重复上报
        mockMvc.perform(post("/inspections").header("Authorization", token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reservoirId\":" + reservoirId + ",\"items\":["
                                + item("坝体坝坡", "正常", null, null)
                                + "," + item("坝体坝坡", "正常", null, null) + "]}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("检查对象重复：坝体坝坡"));

        // 检查结果不在三种之内
        mockMvc.perform(post("/inspections").header("Authorization", token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reservoirId\":" + reservoirId + ",\"items\":["
                                + item("坝体坝坡", "基本正常", null, null) + "]}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(
                        "检查结果只允许：正常、异常、无法检查，当前为「基本正常」"));

        // 超过四类检查对象上限
        mockMvc.perform(post("/inspections").header("Authorization", token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reservoirId\":" + reservoirId + ",\"items\":["
                                + item("坝体坝坡", "正常", null, null)
                                + "," + item("泄水建筑物", "正常", null, null)
                                + "," + item("库岸边坡", "正常", null, null)
                                + "," + item("周边排水通道", "正常", null, null)
                                + "," + item("坝体坝坡", "正常", null, null) + "]}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("检查项最多 4 项，对应四类检查对象"));
    }

    @Test
    void shouldDeleteItemsWithInspection() throws Exception {
        Actor manager = createUser("s5del", 2L);
        Long reservoirId = createReservoir("检查清单水库H");

        Long id = createInspection(manager, reservoirId, ",\"items\":["
                + item("坝体坝坡", "正常", null, null)
                + "," + item("泄水建筑物", "异常", null, null) + "]");
        assertEquals(2, itemsOf(id).size());

        mockMvc.perform(delete("/inspections/" + id).header("Authorization", "Bearer " + manager.token()))
                .andExpect(status().isOk());

        assertEquals(0, itemsOf(id).size());
        assertEquals(null, inspectionMapper.selectById(id));
    }

    @Test
    void shouldReturnItemsOrderedByItemTypeOnDetail() throws Exception {
        Actor manager = createUser("s5ord", 2L);
        Long reservoirId = createReservoir("检查清单水库I");

        // 故意打乱提交顺序，读回时应保持提交/插入顺序而非随机
        Long id = createInspection(manager, reservoirId, ",\"items\":["
                + item("周边排水通道", "正常", null, null)
                + "," + item("坝体坝坡", "正常", null, null) + "]");

        MvcResult result = mockMvc.perform(get("/inspections/" + id)
                        .header("Authorization", "Bearer " + manager.token()))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode items = objectMapper.readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data").path("items");
        String types = items.findValuesAsText("itemType").stream()
                .collect(Collectors.joining(","));
        assertTrue(types.startsWith("周边排水通道"), "应按插入顺序返回，实际：" + types);
    }
}
