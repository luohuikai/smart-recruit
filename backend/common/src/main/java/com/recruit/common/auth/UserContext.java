package com.recruit.common.auth;

import com.recruit.common.exception.BusinessException;

/**
 * 当前登录用户上下文（基于 ThreadLocal）
 */
public class UserContext {

    public record LoginUser(Long userId, String username, String role) {
    }

    private static final ThreadLocal<LoginUser> HOLDER = new ThreadLocal<>();

    public static void set(LoginUser user) {
        HOLDER.set(user);
    }

    public static LoginUser get() {
        return HOLDER.get();
    }

    public static Long userId() {
        LoginUser user = HOLDER.get();
        if (user == null) {
            throw new BusinessException(401, "未登录");
        }
        return user.userId();
    }

    public static String username() {
        LoginUser user = HOLDER.get();
        if (user == null) {
            throw new BusinessException(401, "未登录");
        }
        return user.username();
    }

    public static String role() {
        LoginUser user = HOLDER.get();
        if (user == null) {
            throw new BusinessException(401, "未登录");
        }
        return user.role();
    }

    public static void clear() {
        HOLDER.remove();
    }
}
