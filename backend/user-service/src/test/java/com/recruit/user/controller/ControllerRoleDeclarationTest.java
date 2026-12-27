package com.recruit.user.controller;

import com.recruit.common.auth.RequireRole;
import org.junit.jupiter.api.Test;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.web.bind.annotation.RequestMapping;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 角色判断统一写在接口的 @RequireRole 上（由 AuthInterceptor 校验），服务里不再各写一遍。
 * 这里保证每个接口都写明了谁能调用，新加接口时忘了写会在这里失败。
 */
class ControllerRoleDeclarationTest {

    /** 不走登录态的接口：和网关 JwtAuthFilter、WebConfig 里的白名单一致 */
    private static final Set<String> OPEN_ENDPOINTS = Set.of("/user/auth/login", "/user/auth/register/seeker",
            "/user/auth/register/hr");

    private static final List<Class<?>> CONTROLLERS = List.of(AuthController.class, ProfileController.class,
            AdminUserController.class);

    @Test
    void everyEndpointDeclaresWhoMayCallIt() {
        List<String> missing = new ArrayList<>();
        for (Class<?> controller : CONTROLLERS) {
            for (Method method : controller.getDeclaredMethods()) {
                RequestMapping mapping = AnnotatedElementUtils.findMergedAnnotation(method, RequestMapping.class);
                if (mapping == null) {
                    continue;
                }
                if (method.isAnnotationPresent(RequireRole.class) || controller.isAnnotationPresent(RequireRole.class)) {
                    continue;
                }
                if (!OPEN_ENDPOINTS.contains(pathOf(controller, mapping))) {
                    missing.add(controller.getSimpleName() + "#" + method.getName());
                }
            }
        }

        assertTrue(missing.isEmpty(), "这些接口没有用 @RequireRole 写明谁能调用（登录和注册以外的都要写）：" + missing);
    }

    @Test
    void everyDeclaredRoleIsOneOfTheThreeSystemRoles() {
        List<String> unknown = new ArrayList<>();
        for (Class<?> controller : CONTROLLERS) {
            List<RequireRole> annotations = new ArrayList<>();
            if (controller.isAnnotationPresent(RequireRole.class)) {
                annotations.add(controller.getAnnotation(RequireRole.class));
            }
            for (Method method : controller.getDeclaredMethods()) {
                if (method.isAnnotationPresent(RequireRole.class)) {
                    annotations.add(method.getAnnotation(RequireRole.class));
                }
            }
            for (RequireRole annotation : annotations) {
                for (String role : annotation.value()) {
                    if (!Set.of("SEEKER", "HR", "ADMIN").contains(role)) {
                        unknown.add(controller.getSimpleName() + ": " + role);
                    }
                }
            }
        }

        assertTrue(unknown.isEmpty(), "@RequireRole 里出现了系统没有的角色名：" + unknown);
    }

    /** 接口的完整路径：类上的前缀 + 方法上的路径（和网关、白名单里的写法一致） */
    private static String pathOf(Class<?> controller, RequestMapping mapping) {
        RequestMapping prefix = AnnotatedElementUtils.findMergedAnnotation(controller, RequestMapping.class);
        String base = prefix == null || prefix.path().length == 0 ? "" : prefix.path()[0];
        String path = mapping.path().length == 0 ? "" : mapping.path()[0];
        return (base + path).replaceAll("/+", "/");
    }
}
