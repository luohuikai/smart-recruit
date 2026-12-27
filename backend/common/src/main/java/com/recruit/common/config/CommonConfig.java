package com.recruit.common.config;

import com.recruit.common.util.JwtUtil;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 公共 Bean 配置
 */
@Configuration
public class CommonConfig {

    @Bean
    public JwtUtil jwtUtil(@Value("${jwt.secret}") String secret,
                           @Value("${jwt.expire-hours:24}") long expireHours) {
        return new JwtUtil(secret, expireHours);
    }
}
