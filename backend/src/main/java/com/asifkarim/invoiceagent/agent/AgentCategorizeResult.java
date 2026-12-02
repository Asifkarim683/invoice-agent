package com.asifkarim.invoiceagent.agent;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.util.List;

public record AgentCategorizeResult(
    @JsonProperty("items") @NotNull @Valid List<CategorizedItem> items,
    @JsonProperty("model") @Size(max = 100) String model
) {
    public record CategorizedItem(
        @JsonProperty("line_no") @NotNull @Min(1) Integer lineNo,
        @JsonProperty("category_name") @NotBlank @Size(max = 60) String categoryName,
        @JsonProperty("confidence") @NotNull @DecimalMin("0.0") @DecimalMax("1.0") BigDecimal confidence
    ) {
    }
}
