package com.asifkarim.invoiceagent.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.math.BigDecimal;

@ConfigurationProperties(prefix = "app.workflow")
public record AppWorkflowProperties(
    boolean autoApproveEnabled,
    BigDecimal confidenceThreshold
) {
}
