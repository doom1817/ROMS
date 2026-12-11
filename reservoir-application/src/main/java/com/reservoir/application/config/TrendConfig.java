package com.reservoir.application.config;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/** 启用趋势分析配置绑定。 */
@Configuration
@EnableConfigurationProperties({TrendProperties.class})
public class TrendConfig {
}
