package com.reservoir;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.EnableAspectJAutoProxy;

import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * 启动类必须放在 com.reservoir 根包。
 * 若放在 com.reservoir.app，则 com.reservoir.trigger / infrastructure 等
 * 并列包不会被组件扫描到。
 */
@SpringBootApplication
@MapperScan("com.reservoir.infrastructure.dao.mapper")
@EnableAspectJAutoProxy
@EnableScheduling
public class Application {
    public static void main(String[] args) {
        SpringApplication.run(Application.class, args);
    }
}
