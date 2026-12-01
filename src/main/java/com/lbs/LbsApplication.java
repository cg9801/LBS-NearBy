package com.lbs;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration;

/**
 * LBS 附近 5km 领券系统 · 启动类
 */
@SpringBootApplication
public class LbsApplication {

    public static void main(String[] args) {
        SpringApplication.run(LbsApplication.class, args);
    }
}
