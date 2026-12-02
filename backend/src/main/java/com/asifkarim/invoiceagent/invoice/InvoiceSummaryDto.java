package com.asifkarim.invoiceagent.invoice;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

public record InvoiceSummaryDto(
    String id,
    InvoiceStatus status,
    String vendorName,
    String invoiceNumber,
    LocalDate invoiceDate,
    BigDecimal totalAmount,
    String currency,
    String categoryName,
    BigDecimal overallConfidence,
    String uploadedByName,
    Instant createdAt,
    long blockingIssuesCount
) {
}
