package com.asifkarim.invoiceagent.agent;

import jakarta.validation.constraints.NotBlank;

public record AgentReportResult(
    @NotBlank String narrative,
    String model
) {
}
