package com.asifkarim.invoiceagent.invoice;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

public record InvoiceDetailDto(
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
    LocalDate dueDate,
    BigDecimal subtotal,
    BigDecimal taxAmount,
    Map<String, BigDecimal> fieldConfidence,
    String statusReason,
    List<LineItemDto> lineItems,
    List<ValidationResultDto> validationResults,
    Integer version,
    String uploadedById,
    String mimeType,
    String originalFilename
) {
}
