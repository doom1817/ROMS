package com.reservoir.application.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

/**
 * 密码散列配置（P1a）：bcrypt（强度 cost = 10）替代无盐 SHA-256。
 * bcrypt 输出含算法标记与盐，60 字符，落在既有 password_hash VARCHAR(128) 内，
 * 无存量数据迁移负担（演示账号哈希已在 schema 中重置）。
 */
@Configuration
public class SecurityConfig {

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder(10);
    }
}
