package com.recruit.common.auth;

import com.recruit.common.exception.BusinessException;
import com.recruit.common.util.JwtUtil;
import io.jsonwebtoken.Claims;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;

import java.util.Arrays;

/**
 * JWT 鉴权拦截器
 * 1. 校验 Authorization: Bearer <token>
 * 2. 校验 Redis 中保存的 token 是否一致（支持退出登录/修改密码后强制失效）
 * 3. 解析用户信息写入 UserContext
 * 4. 校验 @RequireRole 角色权限
 */
@Component
@RequiredArgsConstructor
public class AuthInterceptor implements HandlerInterceptor {

    public static final String TOKEN_REDIS_PREFIX = "auth:token:";

    private final JwtUtil jwtUtil;
    private final StringRedisTemplate redisTemplate;

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if ("OPTIONS".equalsIgnoreCase(request.getMethod())) {
            return true;
        }
        if (!(handler instanceof HandlerMethod handlerMethod)) {
            return true;
        }
        String header = request.getHeader("Authorization");
        if (header == null || !header.startsWith("Bearer ")) {
            throw new BusinessException(401, "未登录或登录已过期");
        }
        String token = header.substring(7);
        Claims claims;
        try {
            claims = jwtUtil.parse(token);
        } catch (Exception e) {
            throw new BusinessException(401, "登录已过期或凭证无效");
        }
        Long userId = Long.valueOf(claims.getSubject());
        String stored = redisTemplate.opsForValue().get(TOKEN_REDIS_PREFIX + userId);
        if (stored == null || !stored.equals(token)) {
            throw new BusinessException(401, "登录已失效，请重新登录");
        }
        String role = claims.get("role", String.class);
        String username = claims.get("username", String.class);
        UserContext.set(new UserContext.LoginUser(userId, username, role));

        RequireRole requireRole = handlerMethod.getMethodAnnotation(RequireRole.class);
        if (requireRole == null) {
            requireRole = handlerMethod.getBeanType().getAnnotation(RequireRole.class);
        }
        if (requireRole != null && Arrays.stream(requireRole.value()).noneMatch(r -> r.equals(role))) {
            // 拦截器在 preHandle 中抛异常时，Spring 不会调用它的 afterCompletion，
            // 这里必须自己清掉 ThreadLocal，否则当前用户会残留在工作线程上
            UserContext.clear();
            throw new BusinessException(403, "无权限执行此操作");
        }
        return true;
    }

    @Override
    public void afterCompletion(HttpServletRequest request, HttpServletResponse response, Object handler, Exception ex) {
        UserContext.clear();
    }
}
