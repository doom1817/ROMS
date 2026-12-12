package com.reservoir.application.config;

import com.reservoir.domain.ai.adapter.gateway.ChatCompletionGateway;
import com.reservoir.infrastructure.gateway.HttpChatCompletionGateway;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * AI 能力配置类：启用 AiProperties 属性绑定，并装配 infrastructure 层的对话网关实现。
 */
@Configuration
@EnableConfigurationProperties(AiProperties.class)
public class AiConfig {

    @Bean
    public ChatCompletionGateway chatCompletionGateway(AiProperties properties) {
        return new HttpChatCompletionGateway(
                properties.getBaseUrl(),
                properties.getApiKey(),
                properties.getModel(),
                properties.getTimeout());
    }
}
