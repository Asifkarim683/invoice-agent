package com.asifkarim.invoiceagent.agent;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.math.BigDecimal;
import java.util.List;

public record AgentValidateRequest(
    @JsonProperty("vendor_name") String vendorName,
    @JsonProperty("invoice_number") String invoiceNumber,
    @JsonProperty("invoice_date") String invoiceDate,
    @JsonProperty("due_date") String dueDate,
    @JsonProperty("currency") String currency,
    @JsonProperty("subtotal") BigDecimal subtotal,
    @JsonProperty("tax_amount") BigDecimal taxAmount,
    @JsonProperty("total_amount") BigDecimal totalAmount,
    @JsonProperty("line_items") List<LineItemInput> lineItems,
    @JsonProperty("vendor_history") VendorHistorySummary vendorHistory
) {
    public record LineItemInput(
        @JsonProperty("line_no") Integer lineNo,
        @JsonProperty("description") String description,
        @JsonProperty("quantity") BigDecimal quantity,
        @JsonProperty("unit_price") BigDecimal unitPrice,
        @JsonProperty("line_total") BigDecimal lineTotal
    ) {
    }

    public record VendorHistorySummary(
        @JsonProperty("invoice_count") int invoiceCount,
        @JsonProperty("mean_total") BigDecimal meanTotal,
        @JsonProperty("min_total") BigDecimal minTotal,
        @JsonProperty("max_total") BigDecimal maxTotal,
        @JsonProperty("currencies") List<String> currencies
    ) {
    }
}
