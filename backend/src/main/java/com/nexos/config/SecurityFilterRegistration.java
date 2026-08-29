package com.nexos.config;

import com.nexos.security.RateLimitFilter;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class SecurityFilterRegistration {

    /**
     * Register the rate limit filter with explicit ordering so it runs
     * before the JWT auth filter — rate limiting must reject floods
     * before any token parsing.
     */
    @Bean
    public FilterRegistrationBean<RateLimitFilter> rateLimitRegistration(RateLimitFilter filter) {
        FilterRegistrationBean<RateLimitFilter> registration = new FilterRegistrationBean<>(filter);
        registration.addUrlPatterns("/api/auth/login");
        registration.setOrder(1);
        return registration;
    }
}
