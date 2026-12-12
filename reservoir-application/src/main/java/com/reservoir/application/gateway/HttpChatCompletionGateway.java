package com.reservoir.application.gateway;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.reservoir.application.config.AiProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * OpenAI 兼容接口的对话网关实现。
 *
 * <p>降级原则：任何异常都返回 null 而不是抛出——AI 是辅助能力，
 * 它挂了不能把问答接口拖成 500。日志只记原因类别，不记问题文本与密钥，
 * 问题里常含现场描述，不该落盘。</p>
 *
 * <p>两点兼容处理：</p>
 * <ul>
 *   <li>显式发送 stream=false。部分中转站在未声明时会按流式返回，
 *       响应头变成 application/octet-stream，非流式解析器读不出来。</li>
 *   <li>响应按 byte[] 接收再手动反序列化。接收类型若是 Map 或 String，
 *       RestClient 会先按 Content-Type 挑转换器，遇到不规范的头直接抛
 *       "Error while extracting response"，问题出在响应头而非报文本身。</li>
 * </ul>
 */
@Component
public class HttpChatCompletionGateway implements ChatCompletionGateway {

    private static final Logger log = LoggerFactory.getLogger(HttpChatCompletionGateway.class);

    private final AiProperties properties;
    private final RestClient restClient;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public HttpChatCompletionGateway(AiProperties properties) {
        this.properties = properties;
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout((int) properties.getTimeout().toMillis());
        factory.setReadTimeout((int) properties.getTimeout().toMillis());
        String baseUrl = StringUtils.hasText(properties.getBaseUrl())
                ? properties.getBaseUrl() : "http://localhost";
        this.restClient = RestClient.builder()
                .baseUrl(baseUrl)
                .defaultHeader("Authorization", "Bearer " + properties.getApiKey())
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
            body.put("model", properties.getModel());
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
     * 超时会被 RestClient 包成 EchoRestClientException 一类的运行时异常，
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
