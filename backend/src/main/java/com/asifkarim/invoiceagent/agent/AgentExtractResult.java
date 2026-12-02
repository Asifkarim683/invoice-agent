package com.asifkarim.invoiceagent.agent;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

public record AgentExtractResult(
    @JsonProperty("vendor_name") @Size(max = 255) String vendorName,
    @JsonProperty("invoice_number") @Size(max = 100) String invoiceNumber,
    @JsonProperty("invoice_date") @Pattern(regexp = "^\\d{4}-\\d{2}-\\d{2}$") String invoiceDate,
    @JsonProperty("due_date") @Pattern(regexp = "^\\d{4}-\\d{2}-\\d{2}$") String dueDate,
    @JsonProperty("currency") @Pattern(regexp = "^[A-Z]{3}$") String currency,
    @JsonProperty("subtotal") BigDecimal subtotal,
    @JsonProperty("tax_amount") BigDecimal taxAmount,
    @JsonProperty("total_amount") BigDecimal totalAmount,
    @JsonProperty("line_items") @Valid List<AgentLineItem> lineItems,
    @JsonProperty("field_confidence") Map<String, BigDecimal> fieldConfidence,
    @JsonProperty("overall_confidence") @NotNull @DecimalMin("0.0") @DecimalMax("1.0") BigDecimal overallConfidence,
    @JsonProperty("extraction_method") String extractionMethod,
    @JsonProperty("model") @Size(max = 100) String model
) {
    public record AgentLineItem(
        @JsonProperty("line_no") @NotNull @Min(1) Integer lineNo,
        @JsonProperty("description") @NotBlank @Size(max = 500) String description,
        @JsonProperty("quantity") BigDecimal quantity,
        @JsonProperty("unit_price") BigDecimal unitPrice,
        @JsonProperty("line_total") @NotNull BigDecimal lineTotal
    ) {
    }
}
