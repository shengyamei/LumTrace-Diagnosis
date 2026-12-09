package org.csu.lumtrace.lumtracediagnosis.config;

import org.csu.lumtrace.lumtracediagnosis.interceptor.AuthInterceptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Web MVC 配置：跨域 + 拦截器
 */
@Configuration
public class WebMvcConfig implements WebMvcConfigurer {

    @Autowired
    private AuthInterceptor authInterceptor;

    @Override
    public void addCorsMappings(CorsRegistry registry) {
        registry.addMapping("/**")
                .allowedOriginPatterns("*")
                .allowedMethods("GET", "POST", "PUT", "DELETE", "OPTIONS")
                .allowedHeaders("*")
                .allowCredentials(true)
                .maxAge(3600);
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(authInterceptor)
                .addPathPatterns("/**")
                .excludePathPatterns(
                        "/user/login",
                        "/user/register",
                        "/symptom/list",
                        "/health",
                        "/error",
                        "/favicon.ico",
                        // 模拟挂号页：功能一验收要求【去挂号】可直接跳转，
                        // 演示时在浏览器/手机直接打开，不强制先登录（页面本身不含任何用户数据）
                        "/mock-register.html",
                        "/css/**",
                        "/js/**",
                        "/images/**"
                );
    }
}
