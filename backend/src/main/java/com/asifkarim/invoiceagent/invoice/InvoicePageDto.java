package com.asifkarim.invoiceagent.invoice;

import java.util.List;

public record InvoicePageDto(
    List<InvoiceSummaryDto> content,
    int page,
    int size,
    long totalElements,
    int totalPages
) {
}
