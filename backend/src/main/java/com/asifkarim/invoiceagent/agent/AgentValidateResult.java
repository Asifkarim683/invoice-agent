package com.asifkarim.invoiceagent.agent;

import com.asifkarim.invoiceagent.invoice.ValidationSeverity;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;

public record AgentValidateResult(
    @JsonProperty("findings") @NotNull @Valid List<Finding> findings,
    @JsonProperty("model") @Size(max = 100) String model
) {
    public record Finding(
        @JsonProperty("rule_code") @NotBlank @Size(max = 50) String ruleCode,
        @JsonProperty("severity") @NotNull ValidationSeverity severity,
        @JsonProperty("passed") boolean passed,
        @JsonProperty("message") @NotBlank @Size(max = 500) String message
    ) {
    }
}
