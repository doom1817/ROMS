package com.reservoir.infrastructure.gateway;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.reservoir.domain.ai.adapter.gateway.ChatCompletionGateway;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.util.StringUtils;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * OpenAI 兼容接口的对话网关实现（infrastructure 层外部适配）。
 *
 * <p>降级原则：任何异常都返回 null 而不是抛出——AI 是辅助能力，
 * 它挂了不能把问答接口拖成 500。日志只记原因类别，不记问题文本与密钥。</p>
 */
public class HttpChatCompletionGateway implements ChatCompletionGateway {

    private static final Logger log = LoggerFactory.getLogger(HttpChatCompletionGateway.class);

    private final String model;
    private final RestClient restClient;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public HttpChatCompletionGateway(String baseUrl, String apiKey, String model, Duration timeout) {
        this.model = model;
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        int timeoutMs = timeout == null ? 30_000 : (int) timeout.toMillis();
        factory.setConnectTimeout(timeoutMs);
        factory.setReadTimeout(timeoutMs);
        String resolvedBaseUrl = StringUtils.hasText(baseUrl) ? baseUrl : "http://localhost";
        this.restClient = RestClient.builder()
                .baseUrl(resolvedBaseUrl)
                .defaultHeader("Authorization", "Bearer " + (apiKey == null ? "" : apiKey))
                .defaultHeader("Content-Type", "application/json")
                .defaultHeader("Accept", "application/json")
                .requestFactory(factory)
                .build();
    }

    @Override
    @SuppressWarnings("unchecked")
    public Map<String, Object> complete(List<Map<String, Object>> messages, Map<String, Object> tools) {
        try {
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("model", model);
            body.put("messages", messages);
            // 明确声明非流式，避免网关按流式返回导致响应头与内容不可解析
            body.put("stream", false);
            if (tools != null && !tools.isEmpty()) {
                body.putAll(tools);
            }
            byte[] raw = restClient.post().uri("/chat/completions")
                    .body(body).retrieve().body(byte[].class);
            if (raw == null || raw.length == 0) {
                return null;
            }
            Map<String, Object> result = objectMapper.readValue(
                    new String(raw, StandardCharsets.UTF_8), Map.class);
            Object choices = result.get("choices");
            if (!(choices instanceof List<?> list) || list.isEmpty()) {
                return null;
            }
            Object first = list.get(0);
            if (!(first instanceof Map<?, ?> choice)) {
                return null;
            }
            Object message = choice.get("message");
            return message instanceof Map<?, ?> m ? (Map<String, Object>) m : null;
        } catch (Exception e) {
            log.warn("AI 调用失败，已降级，原因类别：{}", degradationCategory(e));
            return null;
        }
    }

    /**
     * 超时会被 RestClient 包成 RestClientException 一类的运行时异常，
     * 单看外层类名分不出来，必须沿 cause 链找 SocketTimeoutException。
     */
    private String degradationCategory(Exception e) {
        for (Throwable t = e; t != null; t = t.getCause()) {
            if (t instanceof java.net.SocketTimeoutException) {
                return "调用超时";
            }
            if (t instanceof java.net.ConnectException) {
                return "网络连接失败";
            }
            if (t == t.getCause()) {
                break;
            }
        }
        return e instanceof ResourceAccessException ? "网络连接或超时" : "响应格式异常";
    }
}
