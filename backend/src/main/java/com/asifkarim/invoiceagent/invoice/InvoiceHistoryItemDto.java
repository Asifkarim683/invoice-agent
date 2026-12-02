package com.asifkarim.invoiceagent.invoice;

import java.time.Instant;

public record InvoiceHistoryItemDto(
    Instant timestamp,
    String source,
    String actor,
    String title,
    String details
) {
}
