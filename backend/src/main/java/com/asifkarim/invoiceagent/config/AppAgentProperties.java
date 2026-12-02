package com.asifkarim.invoiceagent.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "app.agent")
public record AppAgentProperties(
    String baseUrl,
    String internalKey,
    int timeoutSeconds
) {
}
