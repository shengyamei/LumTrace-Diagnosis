package org.csu.lumtrace.lumtracediagnosis.common.util;

import org.csu.lumtrace.lumtracediagnosis.common.constant.AppConstants;

/**
 * 用户上下文（ThreadLocal 存储当前请求的用户信息）
 */
public final class UserContext {
    private static final ThreadLocal<Long> USER_ID = new ThreadLocal<>();
    private static final ThreadLocal<String> ROLE = new ThreadLocal<>();

    private UserContext() {}

    public static void set(Long userId, String role) {
        USER_ID.set(userId);
        ROLE.set(role);
    }

    public static Long getUserId() {
        return USER_ID.get();
    }

    public static String getRole() {
        return ROLE.get();
    }

    /** 医生或管理员：可跨用户查看诊断记录/报告，可复核报告 */
    public static boolean isDoctorOrAdmin() {
        String role = ROLE.get();
        return AppConstants.ROLE_DOCTOR.equals(role) || AppConstants.ROLE_ADMIN.equals(role);
    }

    public static void clear() {
        USER_ID.remove();
        ROLE.remove();
    }
}
