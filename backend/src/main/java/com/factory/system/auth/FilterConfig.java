package com.factory.system.auth;

import com.factory.system.audit.AuditFilter;
import com.factory.system.audit.AuditLogRepository;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** 注册会话过滤器与审计过滤器，仅拦截 /api/v1/**（健康检查等静态资源路径不受影响）。 */
@Configuration
public class FilterConfig {

    @Bean
    public FilterRegistrationBean<SessionAuthFilter> sessionAuthFilter() {
        FilterRegistrationBean<SessionAuthFilter> bean = new FilterRegistrationBean<>(new SessionAuthFilter());
        bean.addUrlPatterns("/api/v1/*");
        bean.setOrder(1);
        return bean;
    }

    /** R23 审计过滤器：在会话认证之后运行（order 2），记录关键写操作。 */
    @Bean
    public FilterRegistrationBean<AuditFilter> auditFilter(AuditLogRepository auditLogs) {
        FilterRegistrationBean<AuditFilter> bean = new FilterRegistrationBean<>(new AuditFilter(auditLogs));
        bean.addUrlPatterns("/api/v1/*");
        bean.setOrder(2);
        return bean;
    }
}
