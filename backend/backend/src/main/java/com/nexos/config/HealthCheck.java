package com.nexos.config;

import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.actuate.health.HealthIndicator;
import org.springframework.stereotype.Component;

@Component
public class HealthCheck implements HealthIndicator {

    @Override
    public Health health() {
        return Health.up()
                .withDetail("service", "nexos-backend")
                .withDetail("version", "0.1.0")
                .build();
    }
}