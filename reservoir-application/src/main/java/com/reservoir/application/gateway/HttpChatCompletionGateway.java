package com.reservoir.application.gateway;

import com.reservoir.application.config.AiProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * OpenAI 兼容接口的对话网关实现。
 *
 * <p>降级原则：任何异常都返回 null 而不是抛出——AI 是辅助能力，
 * 它挂了不能把问答接口拖成 500。日志只记原因类别，不记问题文本与密钥，
 * 问题里常含现场描述，不该落盘。</p>
 */
@Component
public class HttpChatCompletionGateway implements ChatCompletionGateway {

    private static final Logger log = LoggerFactory.getLogger(HttpChatCompletionGateway.class);

    private final AiProperties properties;
    private final RestClient restClient;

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
            if (tools != null && !tools.isEmpty()) {
                body.putAll(tools);
            }
            Map<String, Object> result = restClient.post().uri("/chat/completions")
                    .body(body).retrieve().body(Map.class);
            Object choices = result == null ? null : result.get("choices");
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

    private String degradationCategory(Exception e) {
        return e instanceof ResourceAccessException ? "网络连接或超时" : "响应格式异常";
    }
}
