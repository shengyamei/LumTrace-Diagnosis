package org.csu.lumtrace.lumtracediagnosis.service;

import org.csu.lumtrace.lumtracediagnosis.common.exception.BusinessException;
import org.csu.lumtrace.lumtracediagnosis.common.util.JwtUtil;
import org.csu.lumtrace.lumtracediagnosis.dto.request.LoginRequest;
import org.csu.lumtrace.lumtracediagnosis.dto.request.RegisterRequest;
import org.csu.lumtrace.lumtracediagnosis.entity.User;
import org.csu.lumtrace.lumtracediagnosis.mapper.UserMapper;
import org.csu.lumtrace.lumtracediagnosis.service.impl.UserServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 用户模块回归测试：锁定「登录可用」与「密码不入参出参」两条底线。
 * <p>
 * 锁定点：SHA-256 标准摘要值（曾出现负字节格式化错误导致登录全部失败）、
 * 注册后不回传摘要、重复用户名返回 400 而非 500。
 */
class UserServiceImplTest {

    /** 标准 SHA-256("123456")，锁定摘要算法不回归 */
    private static final String SHA256_123456 =
            "8d969eef6ecad3c29a3a629280e686cf0c3f5d5a86aff3ca12020c923adc6c92";

    private UserMapper userMapper;
    private UserServiceImpl service;

    @BeforeEach
    void setUp() {
        userMapper = mock(UserMapper.class);

        JwtUtil jwtUtil = new JwtUtil();
        ReflectionTestUtils.setField(jwtUtil, "secret", "lumtrace-unit-test-secret-key-0123456789");
        ReflectionTestUtils.setField(jwtUtil, "expireMinutes", 60L);
        jwtUtil.init();

        service = new UserServiceImpl();
        ReflectionTestUtils.setField(service, "userMapper", userMapper);
        ReflectionTestUtils.setField(service, "jwtUtil", jwtUtil);
    }

    @Test
    @DisplayName("登录：库中摘要与标准 SHA-256 一致时签发 Token")
    void shouldLoginWithCorrectPassword() {
        when(userMapper.selectByUsername("patient01")).thenReturn(user(SHA256_123456, 1));

        Map<String, Object> result = service.login(login());

        assertEquals("patient01", result.get("username"));
        assertEquals("PATIENT", result.get("role"));
        assertNotNull(result.get("token"));
    }

    @Test
    @DisplayName("登录：密码不符返回 401")
    void shouldRejectWrongPassword() {
        when(userMapper.selectByUsername("patient01")).thenReturn(user(SHA256_123456, 1));

        LoginRequest req = login();
        req.setPassword("wrong-password");
        BusinessException e = assertThrows(BusinessException.class, () -> service.login(req));

        assertEquals(401, e.getCode());
    }

    @Test
    @DisplayName("登录：账号被禁用返回 403")
    void shouldRejectDisabledUser() {
        when(userMapper.selectByUsername("patient01")).thenReturn(user(SHA256_123456, 0));

        BusinessException e = assertThrows(BusinessException.class, () -> service.login(login()));

        assertEquals(403, e.getCode());
    }

    @Test
    @DisplayName("注册：密码按 SHA-256 落库，返回值不含摘要")
    void shouldHashPasswordAndMaskIt() {
        when(userMapper.countByUsername("newbie")).thenReturn(0);
        AtomicReference<String> stored = new AtomicReference<>();
        when(userMapper.insert(any(User.class))).thenAnswer(inv -> {
            stored.set(inv.getArgument(0, User.class).getPassword());
            return 1;
        });

        RegisterRequest req = new RegisterRequest();
        req.setUsername("newbie");
        req.setPassword("123456");
        User created = service.register(req);

        assertEquals(SHA256_123456, stored.get());
        assertNull(created.getPassword());
        assertEquals("PATIENT", created.getRole());
    }

    @Test
    @DisplayName("注册：用户名重复返回 400 而非 500")
    void shouldRejectDuplicateUsername() {
        when(userMapper.countByUsername("patient01")).thenReturn(1);

        RegisterRequest req = new RegisterRequest();
        req.setUsername("patient01");
        req.setPassword("123456");
        BusinessException e = assertThrows(BusinessException.class, () -> service.register(req));

        assertEquals(400, e.getCode());
    }

    private User user(String password, int status) {
        User u = new User();
        u.setId(2L);
        u.setUsername("patient01");
        u.setNickname("演示患者");
        u.setPassword(password);
        u.setRole("PATIENT");
        u.setStatus(status);
        return u;
    }

    private LoginRequest login() {
        LoginRequest req = new LoginRequest();
        req.setUsername("patient01");
        req.setPassword("123456");
        return req;
    }
}
