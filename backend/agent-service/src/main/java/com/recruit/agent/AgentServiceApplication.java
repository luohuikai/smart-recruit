package com.recruit.agent;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cloud.openfeign.EnableFeignClients;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * agent-service。
 * 自从有了自己的数据层（AI 调用日志、异步任务），这里要扫描 Mapper；
 * 异步任务算完后要回写 biz-service，所以要 Feign；任务靠定时轮询兜底恢复，所以要调度。
 */
@SpringBootApplication(scanBasePackages = {"com.recruit.agent", "com.recruit.common"})
@MapperScan("com.recruit.agent.mapper")
@EnableFeignClients("com.recruit.agent.feign")
@EnableScheduling
public class AgentServiceApplication {

    public static void main(String[] args) {
        SpringApplication.run(AgentServiceApplication.class, args);
    }
}
