package com.recruit.biz;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cloud.openfeign.EnableFeignClients;

@SpringBootApplication(scanBasePackages = {"com.recruit.biz", "com.recruit.common"})
@MapperScan("com.recruit.biz.mapper")
@EnableFeignClients("com.recruit.biz.feign")
public class BizServiceApplication {

    public static void main(String[] args) {
        SpringApplication.run(BizServiceApplication.class, args);
    }
}
