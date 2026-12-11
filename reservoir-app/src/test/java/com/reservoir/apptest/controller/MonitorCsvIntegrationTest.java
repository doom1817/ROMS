package com.reservoir.apptest.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.reservoir.infrastructure.dao.mapper.MonitorDataMapper;
import com.reservoir.infrastructure.dao.mapper.ReservoirMapper;
import com.reservoir.infrastructure.dao.mapper.SysUserMapper;
import com.reservoir.infrastructure.dao.mapper.WarningMapper;
import com.reservoir.infrastructure.dao.po.MonitorDataPO;
import com.reservoir.infrastructure.dao.po.ReservoirPO;
import com.reservoir.infrastructure.dao.po.SysUserPO;
import com.reservoir.infrastructure.dao.po.WarningPO;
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
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * P4 监测数据 CSV 导入导出 HTTP 集成测试（改进方案 §5.2 与 §7.2 P4 验收）：
 * 逐行校验与文件真实行号、导入不自动生成预警但回传超阈值条数、重复行判重、
 * 表头不符与超 2000 行整单拒绝、导出超 1000 行返回 400、导出含 UTF-8 BOM 且无敏感字段。
 * 测试数据运行时创建，事务自动回滚。
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class MonitorCsvIntegrationTest {
    /** 123456 的 bcrypt 摘要（cost=10），与其余集成测试一致 */
    static final String PASSWORD_HASH = "$2a$10$tI.ko8eR/baqKJ4l3LRvD.y7mpuX1Zhw8fMiXNrzPQ4.qejDw5xqO";

    private static final String HEADER =
            "\uFEFFreservoirName,monitorTime,waterLevel,rainfall,storageCapacity,dataSource,remark\r\n";

    @Autowired
    MockMvc mockMvc;
    @Autowired
    ObjectMapper objectMapper;
    @Autowired
    SysUserMapper userMapper;
    @Autowired
    ReservoirMapper reservoirMapper;
    @Autowired
    MonitorDataMapper monitorDataMapper;
    @Autowired
    WarningMapper warningMapper;

    private String loginManager(String prefix) throws Exception {
        SysUserPO row = new SysUserPO();
        row.setUsername(prefix + System.nanoTime());
        row.setPasswordHash(PASSWORD_HASH);
        row.setRealName("导入验收员");
        row.setRoleId(2L);
        row.setStatus(1);
        userMapper.insert(row);
        MvcResult result = mockMvc.perform(post("/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + row.getUsername() + "\",\"password\":\"123456\"}"))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data").path("token").asText();
    }

    private Long createReservoir(String name, String warningWaterLevel, String warningRainfall) {
        ReservoirPO po = new ReservoirPO();
        po.setReservoirName(name);
        po.setLocation("测试位置");
        po.setWarningWaterLevel(new BigDecimal(warningWaterLevel));
        po.setWarningRainfall(new BigDecimal(warningRainfall));
        reservoirMapper.insert(po);
        return po.getId();
    }

    private MvcResult importCsv(String token, String content) throws Exception {
        MockMultipartFile file = new MockMultipartFile("file", "monitor.csv", "text/csv",
                content.getBytes(StandardCharsets.UTF_8));
        return mockMvc.perform(multipart("/monitor-data/import").file(file)
                        .header("Authorization", "Bearer " + token))
                .andReturn();
    }

    private JsonNode importData(String token, String content) throws Exception {
        MvcResult result = importCsv(token, content);
        assertEquals(200, result.getResponse().getStatus(), result.getResponse().getContentAsString(StandardCharsets.UTF_8));
        return objectMapper.readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8)).path("data");
    }

    private List<MonitorDataPO> dataOf(Long reservoirId) {
        return monitorDataMapper.selectList(new LambdaQueryWrapper<MonitorDataPO>()
                .eq(MonitorDataPO::getReservoirId, reservoirId));
    }

    @Test
    void shouldImportValidRowsAndReportActualLineNumbers() throws Exception {
        String token = loginManager("p4mgr");
        Long reservoirId = createReservoir("导入验收水库", "125.00", "50.00");
        // 第 2 行起为数据行：第 2、3、6、8 行合法；第 4 行水库名为空、第 5 行水库不存在、第 7 行时间格式错误、第 9 行数值为负
        StringBuilder csv = new StringBuilder(HEADER);
        csv.append("导入验收水库,2026-05-01 08:00:00,124.10,10.00,800.00,,正常记录\r\n");
        csv.append("导入验收水库,2026-05-01 09:00:00,124.20,11.00,800.00,自动监测站,\r\n");
        csv.append(",2026-05-01 10:00:00,124.30,,800.00,,\r\n");
        csv.append("不存在的水库,2026-05-01 11:00:00,124.40,,800.00,,\r\n");
        csv.append("导入验收水库,2026-05-01 12:00:00,126.00,,800.00,,\r\n");
        csv.append("导入验收水库,2026/05/01 13:00,124.50,,800.00,,\r\n");
        csv.append("导入验收水库,2026-05-01 14:00:00,124.60,,800.00,,\r\n");
        csv.append("导入验收水库,2026-05-01 15:00:00,-1,,800.00,,\r\n");

        JsonNode data = importData(token, csv.toString());

        // 行号 = 文件实际行号（表头第 1 行，数据第 2 行起），与用户在 Excel 里看到的一致
        assertEquals(4, data.path("successCount").asInt());
        assertEquals(4, data.path("failCount").asInt());
        assertEquals(4, dataOf(reservoirId).size());
        List<Integer> rows = new ArrayList<>();
        data.path("errors").forEach(error -> rows.add(error.path("row").asInt()));
        assertEquals(List.of(4, 5, 7, 9), rows);
        assertTrue(data.path("errors").get(0).path("message").asText().contains("水库名称为空"));
        assertTrue(data.path("errors").get(1).path("message").asText().contains("水库不存在"));
        assertTrue(data.path("errors").get(2).path("message").asText().contains("时间格式错误"));
        assertTrue(data.path("errors").get(3).path("message").asText().contains("不能为负数"));
    }

    @Test
    void shouldNotGenerateWarningOnImportButReportOverThresholdCount() throws Exception {
        String token = loginManager("p4mgr");
        Long reservoirId = createReservoir("导入超限水库", "125.00", "50.00");
        StringBuilder csv = new StringBuilder(HEADER);
        csv.append("导入超限水库,2026-06-01 08:00:00,126.00,60.00,800.00,,\r\n");
        csv.append("导入超限水库,2026-06-01 09:00:00,124.00,10.00,800.00,,\r\n");

        JsonNode data = importData(token, csv.toString());

        assertEquals(2, data.path("successCount").asInt());
        assertEquals(0, data.path("failCount").asInt());
        // 水位与雨量同时越限的一行只算 1 条超限数据，前端据此提示"有 M 条超过阈值"
        assertEquals(1, data.path("overThresholdCount").asInt());
        // 导入不触发预警生成，避免几十上百条预警淹没预警列表
        assertEquals(0L, warningMapper.selectCount(new LambdaQueryWrapper<WarningPO>()
                .eq(WarningPO::getReservoirId, reservoirId)).longValue());
    }

    @Test
    void shouldRejectRowsDuplicatingExistingOrSiblingRows() throws Exception {
        String token = loginManager("p4mgr");
        Long reservoirId = createReservoir("导入判重水库", "125.00", "50.00");
        StringBuilder first = new StringBuilder(HEADER);
        first.append("导入判重水库,2026-07-01 08:00:00,124.00,10.00,800.00,,\r\n");
        importData(token, first.toString());

        // 第 2 行与库中已有记录重复，第 3 行与文件内第 2 行重复
        StringBuilder second = new StringBuilder(HEADER);
        second.append("导入判重水库,2026-07-01 08:00:00,124.00,10.00,800.00,,\r\n");
        second.append("导入判重水库,2026-07-01 08:00:00,124.00,10.00,800.00,,\r\n");
        JsonNode data = importData(token, second.toString());

        assertEquals(0, data.path("successCount").asInt());
        assertEquals(2, data.path("failCount").asInt());
        List<Integer> rows = new ArrayList<>();
        data.path("errors").forEach(error -> rows.add(error.path("row").asInt()));
        assertEquals(List.of(2, 3), rows);
        assertTrue(data.path("errors").get(0).path("message").asText().contains("重复"));
        assertEquals(1, dataOf(reservoirId).size());
    }

    @Test
    void shouldRejectWrongHeaderAndOverRowLimit() throws Exception {
        String token = loginManager("p4mgr");
        MockMultipartFile badHeader = new MockMultipartFile("file", "bad.csv", "text/csv",
                ("\uFEFF水库,时间,水位\r\n某水库,2026-07-01 08:00:00,124.00\r\n").getBytes(StandardCharsets.UTF_8));
        mockMvc.perform(multipart("/monitor-data/import").file(badHeader)
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("表头")));

        StringBuilder tooMany = new StringBuilder(HEADER);
        for (int i = 0; i < 2001; i++) {
            tooMany.append("导入超限水库,2026-07-01 08:00:00,124.00,,,,\r\n");
        }
        mockMvc.perform(multipart("/monitor-data/import").file(new MockMultipartFile("file", "big.csv",
                                "text/csv", tooMany.toString().getBytes(StandardCharsets.UTF_8)))
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("2000")));
    }

    @Test
    void shouldRejectNonUtf8File() throws Exception {
        String token = loginManager("p4mgr");
        // GBK 编码的中文在 UTF-8 严格解码下必然失败，应提示另存为 UTF-8 而不是落成乱码水库名
        byte[] gbk = (HEADER + "导入验收水库,2026-07-01 08:00:00,124.00,,,,\r\n")
                .getBytes(java.nio.charset.Charset.forName("GBK"));
        mockMvc.perform(multipart("/monitor-data/import")
                        .file(new MockMultipartFile("file", "gbk.csv", "text/csv", gbk))
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("UTF-8")));
    }

    @Test
    void shouldRejectExportOverLimit() throws Exception {
        String token = loginManager("p4mgr");
        Long reservoirId = createReservoir("导出上限水库", "125.00", "50.00");
        insertMany(reservoirId, 1001);
        mockMvc.perform(get("/monitor-data/export").param("reservoirId", reservoirId.toString())
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("1000")));
    }

    @Test
    void shouldExportCsvWithBomAndWithoutSensitiveFields() throws Exception {
        String token = loginManager("p4mgr");
        Long reservoirId = createReservoir("导出验收水库", "125.00", "50.00");
        insertMany(reservoirId, 2);
        MvcResult result = mockMvc.perform(get("/monitor-data/export")
                        .param("reservoirId", reservoirId.toString())
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andReturn();
        byte[] body = result.getResponse().getContentAsByteArray();
        String csv = new String(body, StandardCharsets.UTF_8);

        // Excel 靠 BOM 判定 UTF-8，无 BOM 时中文水库名打开即乱码
        assertEquals((byte) 0xEF, body[0]);
        assertEquals((byte) 0xBB, body[1]);
        assertEquals((byte) 0xBF, body[2]);
        assertTrue(csv.contains("reservoirName,monitorTime,waterLevel,rainfall,storageCapacity,dataSource,remark"));
        assertTrue(csv.contains("导出验收水库"));
        // 白名单：任何响应都不得出现密码或摘要字段
        assertFalse(csv.toLowerCase().contains("password"));
        assertFalse(csv.toLowerCase().contains("hash"));
        // 表头 1 行 + 数据 2 行（split 丢弃末尾空串）
        assertEquals(3, csv.split("\r\n").length);
    }

    @Test
    void shouldExportThenImportRoundTrip() throws Exception {
        String token = loginManager("p4mgr");
        Long sourceId = createReservoir("往返来源水库", "125.00", "50.00");
        Long targetId = createReservoir("往返目标水库", "125.00", "50.00");
        MonitorDataPO po = new MonitorDataPO();
        po.setReservoirId(sourceId);
        po.setMonitorTime(LocalDateTime.of(2026, 8, 1, 6, 30));
        po.setWaterLevel(new BigDecimal("124.33"));
        po.setRainfall(new BigDecimal("8.00"));
        po.setStorageCapacity(new BigDecimal("790.00"));
        po.setDataSource("人工录入");
        po.setRemark("含,逗号与\"引号\"的备注");
        po.setVoided(false);
        po.setVersion(0);
        monitorDataMapper.insert(po);

        MvcResult result = mockMvc.perform(get("/monitor-data/export")
                        .param("reservoirId", sourceId.toString())
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andReturn();
        String exported = new String(result.getResponse().getContentAsByteArray(), StandardCharsets.UTF_8)
                .replace("往返来源水库", "往返目标水库");

        // 导出的文件应能原样导回（改水库名后无重复），验证列序与转义自洽
        JsonNode data = importData(token, exported);
        assertEquals(1, data.path("successCount").asInt());
        assertEquals(0, data.path("failCount").asInt());
        MonitorDataPO imported = dataOf(targetId).get(0);
        assertEquals(0, new BigDecimal("124.33").compareTo(imported.getWaterLevel()));
        assertEquals("含,逗号与\"引号\"的备注", imported.getRemark());
    }

    private void insertMany(Long reservoirId, int count) {
        LocalDateTime base = LocalDateTime.of(2026, 1, 1, 0, 0);
        for (int i = 0; i < count; i++) {
            MonitorDataPO po = new MonitorDataPO();
            po.setReservoirId(reservoirId);
            po.setMonitorTime(base.plusMinutes(i));
            po.setWaterLevel(new BigDecimal("124.00"));
            po.setDataSource("批量");
            po.setVoided(false);
            po.setVersion(0);
            monitorDataMapper.insert(po);
        }
    }
}
