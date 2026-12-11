package com.reservoir.trigger.handler;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.reservoir.types.common.ApiResponse;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.MediaType;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

/**
 * 拦截器统一 JSON 响应写出工具。依赖 Servlet API，放在 trigger 层。
 */
public final class ResponseWriter {
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private ResponseWriter() {
    }

    public static void write(HttpServletResponse response, int code, String message) throws IOException {
        response.setStatus(code);
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.getWriter().write(MAPPER.writeValueAsString(ApiResponse.error(code, message)));
    }
}
