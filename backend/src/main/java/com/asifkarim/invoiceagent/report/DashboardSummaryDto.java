package com.asifkarim.invoiceagent.report;

import java.math.BigDecimal;
import java.util.List;

public record DashboardSummaryDto(
    String month,
    BigDecimal totalSpend,
    long invoicesProcessed,
    long awaitingReview,
    double autoApprovedRate,
    List<CategorySpend> spendByCategory,
    List<MonthlySpend> spendByMonth,
    List<VendorSpend> topVendors
) {
    public record CategorySpend(
        String categoryId,
        String category,
        BigDecimal amount
    ) {
    }

    public record MonthlySpend(
        String month,
        BigDecimal amount
    ) {
    }

    public record VendorSpend(
        String vendor,
        BigDecimal amount,
        long invoiceCount
    ) {
    }
}
