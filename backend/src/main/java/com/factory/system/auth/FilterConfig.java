package com.factory.system.auth;

import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** 注册会话过滤器，仅拦截 /api/v1/**（健康检查等静态资源路径不受影响）。 */
@Configuration
public class FilterConfig {

    @Bean
    public FilterRegistrationBean<SessionAuthFilter> sessionAuthFilter() {
        FilterRegistrationBean<SessionAuthFilter> bean = new FilterRegistrationBean<>(new SessionAuthFilter());
        bean.addUrlPatterns("/api/v1/*");
        bean.setOrder(1);
        return bean;
    }
}
