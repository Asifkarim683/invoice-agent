package com.asifkarim.invoiceagent.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "app.security")
public record AppSecurityProperties(
    String jwtSecret,
    long accessTtlMinutes,
    long refreshTtlDays,
    boolean cookieSecure,
    int maxFailedAttempts,
    long lockMinutes,
    String seedAdminEmail,
    String seedAdminPassword
) {
}
