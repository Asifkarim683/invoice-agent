package com.asifkarim.invoiceagent.agent;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.math.BigDecimal;
import java.util.List;

public record AgentCategorizeRequest(
    @JsonProperty("vendor_name") String vendorName,
    @JsonProperty("line_items") List<LineItemInput> lineItems,
    @JsonProperty("categories") List<CategoryOption> categories,
    @JsonProperty("recent_corrections") List<CorrectionExample> recentCorrections
) {
    public record LineItemInput(
        @JsonProperty("line_no") Integer lineNo,
        @JsonProperty("description") String description,
        @JsonProperty("line_total") BigDecimal lineTotal
    ) {
    }

    public record CategoryOption(
        @JsonProperty("name") String name,
        @JsonProperty("description") String description
    ) {
    }

    public record CorrectionExample(
        @JsonProperty("vendor_name") String vendorName,
        @JsonProperty("description") String description,
        @JsonProperty("category_name") String categoryName
    ) {
    }
}
