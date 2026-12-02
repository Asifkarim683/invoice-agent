package com.asifkarim.invoiceagent.agent;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.math.BigDecimal;
import java.util.List;

public record AgentReportRequest(
    String period,
    String currency,
    @JsonProperty("total_spend") BigDecimal totalSpend,
    @JsonProperty("approved_count") long approvedCount,
    @JsonProperty("auto_approved_count") long autoApprovedCount,
    @JsonProperty("needs_review_count") long needsReviewCount,
    @JsonProperty("rejected_count") long rejectedCount,
    @JsonProperty("previous_month_spend") BigDecimal previousMonthSpend,
    @JsonProperty("by_category") List<CategoryBreakdown> byCategory,
    @JsonProperty("top_vendors") List<VendorBreakdown> topVendors
) {
    public record CategoryBreakdown(
        String category,
        BigDecimal amount,
        @JsonProperty("invoice_count") long invoiceCount
    ) {
    }

    public record VendorBreakdown(
        String vendor,
        BigDecimal amount,
        @JsonProperty("invoice_count") long invoiceCount
    ) {
    }
}
