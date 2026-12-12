package com.reservoir.apptest.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.reservoir.infrastructure.dao.mapper.AttachmentMapper;
import com.reservoir.infrastructure.dao.po.AttachmentPO;
import com.reservoir.infrastructure.dao.po.SysUserPO;
import com.reservoir.infrastructure.dao.mapper.SysUserMapper;
import com.reservoir.infrastructure.dao.mapper.ReservoirMapper;
import com.reservoir.infrastructure.dao.po.ReservoirPO;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;

import java.util.Base64;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 附件接口集成测试：上传 → 绑定 → 查询 → 删除 全流程。 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class FileUploadIntegrationTest {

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
    AttachmentMapper attachmentMapper;

    private String loginAdmin() throws Exception {
        SysUserPO admin = userMapper.selectById(1L);
        if (admin == null) {
            admin = new SysUserPO();
            admin.setUsername("file-admin");
            admin.setPasswordHash("$2a$10$tI.ko8eR/baqKJ4l3LRvD.y7mpuX1Zhw8fMiXNrzPQ4.qejDw5xqO");
            admin.setRealName("文件测试管理员");
            admin.setRoleId(1L);
            admin.setStatus(1);
            userMapper.insert(admin);
        }
        MvcResult result = mockMvc.perform(post("/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + admin.getUsername() + "\",\"password\":\"123456\"}"))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString())
                .path("data").path("token").asText();
    }

    @Test
    void shouldUploadBindQueryAndDelete() throws Exception {
        String token = loginAdmin();

        ReservoirPO reservoir = new ReservoirPO();
        reservoir.setReservoirName("附件测试水库");
        reservoirMapper.insert(reservoir);

        MvcResult uploaded = mockMvc.perform(multipart("/files/upload")
                        .file(new MockMultipartFile("file", "现场.png", "image/png", PNG))
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.url").exists())
                .andReturn();
        JsonNode data = objectMapper.readTree(uploaded.getResponse().getContentAsString()).path("data");
        Long fileId = data.path("fileId").asLong();

        AttachmentPO pending = attachmentMapper.selectById(fileId);
        assertNotNull(pending);
        assertEquals("PENDING", pending.getTargetType());

        // 用隐患上报作为绑定入口
        MvcResult created = mockMvc.perform(post("/hazards")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reservoirId\":" + reservoir.getId() + ",\"hazardTitle\":\"带图隐患\",\"attachmentIds\":[" + fileId + "]}"))
                .andExpect(status().isOk())
                .andReturn();
        Long hazardId = objectMapper.readTree(created.getResponse().getContentAsString())
                .path("data").path("id").asLong();

        assertEquals("HAZARD", attachmentMapper.selectById(fileId).getTargetType());
        assertEquals(hazardId, attachmentMapper.selectById(fileId).getTargetId());

        mockMvc.perform(get("/files")
                        .param("targetType", "HAZARD")
                        .param("targetId", String.valueOf(hazardId))
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].available").value(true));

        // 已绑定业务记录的附件一律不能通过文件接口删除，须通过编辑业务记录移除
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .delete("/files/" + fileId).header("Authorization", "Bearer " + token))
                .andExpect(status().isConflict());
        assertNotNull(attachmentMapper.selectById(fileId));
    }
}
