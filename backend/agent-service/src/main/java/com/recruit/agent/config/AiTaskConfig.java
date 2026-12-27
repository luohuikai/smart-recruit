package com.recruit.agent.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

/**
 * 执行 AI 异步任务的工作线程。
 * 线程数固定、队列很短：大模型调用一次要几秒到几十秒，线程多了只会把下游挤慢。
 * 队列满了新任务不会被丢掉，而是留在任务表里等下一次轮询。
 */
@Configuration
public class AiTaskConfig {

    @Bean("aiTaskExecutor")
    public ThreadPoolTaskExecutor aiTaskExecutor(@Value("${agent.task.workers:2}") int workers) {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(Math.max(1, workers));
        executor.setMaxPoolSize(Math.max(1, workers));
        executor.setQueueCapacity(20);
        executor.setThreadNamePrefix("ai-task-");
        return executor;
    }
}
