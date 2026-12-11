package com.reservoir.application.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * AI 服务配置属性，对应配置前缀 reservoir.ai。
 * 未配置 api-key 或 enabled=false 时，报告与问答全部走本地降级，不发起任何外部请求。
 */
@ConfigurationProperties(prefix = "reservoir.ai")
public class AiProperties {
    private boolean enabled;
    private String baseUrl;
    private String apiKey;
    private String model;
    /** HTTP 连接与读取超时，默认 30 秒 */
    private Duration timeout = Duration.ofSeconds(30);

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public String getBaseUrl() {
        return baseUrl;
    }

    public void setBaseUrl(String baseUrl) {
        this.baseUrl = baseUrl;
    }

    public String getApiKey() {
        return apiKey;
    }

    public void setApiKey(String apiKey) {
        this.apiKey = apiKey;
    }

    public String getModel() {
        return model;
    }

    public void setModel(String model) {
        this.model = model;
    }

    public Duration getTimeout() {
        return timeout;
    }

    public void setTimeout(Duration timeout) {
        this.timeout = timeout;
    }
}
