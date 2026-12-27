package com.recruit.common.auth;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 角色权限注解，可标注在 Controller 类或方法上（方法上的优先），由 AuthInterceptor 统一校验。
 *
 * 约定：谁能调某个接口，只在这里声明，服务层不再判断角色；服务里只保留和数据有关的归属校验
 * （是不是本人的投递、是不是自己发布的岗位）。每个模块的 ControllerRoleDeclarationTest 保证接口都写了，
 * 并且和“谁能调用”的那张表一致。
 */
@Target({ElementType.METHOD, ElementType.TYPE})
@Retention(RetentionPolicy.RUNTIME)
public @interface RequireRole {

    /**
     * 允许访问的角色: SEEKER / HR / ADMIN
     */
    String[] value();
}
