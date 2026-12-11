package com.reservoir.application.config;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/**
 * AI 能力配置类，启用 AiProperties 属性绑定。
 */
@Configuration
@EnableConfigurationProperties(AiProperties.class)
public class AiConfig {
}
