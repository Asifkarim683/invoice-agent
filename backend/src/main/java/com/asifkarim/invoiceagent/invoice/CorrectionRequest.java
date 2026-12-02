package com.asifkarim.invoiceagent.invoice;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

public record CorrectionRequest(
    @NotNull(message = "Version is required.") Integer version,
    @Size(max = 255) String vendorName,
    @Size(max = 100) String invoiceNumber,
    LocalDate invoiceDate,
    LocalDate dueDate,
    @Pattern(regexp = "^[A-Z]{3}$", message = "Currency must be a 3-letter uppercase code.") String currency,
    BigDecimal subtotal,
    BigDecimal taxAmount,
    BigDecimal totalAmount,
    @Valid List<CorrectionLineItem> lineItems
) {
    public record CorrectionLineItem(
        Integer lineNo,
        @NotBlank(message = "Line item description is required.") @Size(max = 500) String description,
        BigDecimal quantity,
        BigDecimal unitPrice,
        @NotNull(message = "Line total is required.") BigDecimal lineTotal,
        String categoryId
    ) {
    }
}
