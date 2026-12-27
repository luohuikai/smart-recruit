package com.recruit.common.config;

import com.recruit.common.auth.AuthInterceptor;
import com.recruit.common.auth.ServiceTokenInterceptor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Web MVC 配置：注册鉴权拦截器
 * 注意: 跨域(CORS)统一由网关 gateway 处理，服务端不再重复添加 CORS 响应头，
 * 否则会返回重复的 Access-Control-Allow-Origin 导致浏览器拒绝请求
 */
@Configuration
public class WebConfig implements WebMvcConfigurer {

    /** 服务间内部接口的统一前缀：不走用户登录态，只认服务间凭证；网关不路由这个前缀 */
    public static final String INTERNAL_PATH = "/internal/**";

    private final AuthInterceptor authInterceptor;
    private final ServiceTokenInterceptor serviceTokenInterceptor;

    public WebConfig(AuthInterceptor authInterceptor, @Value("${service.token:}") String serviceToken) {
        this.authInterceptor = authInterceptor;
        this.serviceTokenInterceptor = new ServiceTokenInterceptor(serviceToken);
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        // 鉴权拦截器固定排在最前（order=0），各服务附加的拦截器排在其后，才能拿到当前登录用户
        registry.addInterceptor(authInterceptor)
                .addPathPatterns("/**")
                .excludePathPatterns(
                        "/user/auth/login",
                        "/user/auth/register/**",
                        "/error",
                        "/favicon.ico",
                        INTERNAL_PATH
                )
                .order(0);
        // /internal/** 没有用户登录态，改由服务间凭证保护
        registry.addInterceptor(serviceTokenInterceptor)
                .addPathPatterns(INTERNAL_PATH)
                .order(0);
    }
}
