package com.asifkarim.invoiceagent.invoice;

import java.math.BigDecimal;

public record LineItemDto(
    Integer lineNo,
    String description,
    BigDecimal quantity,
    BigDecimal unitPrice,
    BigDecimal lineTotal,
    String categoryId,
    BigDecimal categoryConfidence
) {
    public static LineItemDto from(LineItem item) {
        return new LineItemDto(
            item.getLineNo(),
            item.getDescription(),
            item.getQuantity(),
            item.getUnitPrice(),
            item.getLineTotal(),
            item.getCategory() != null ? item.getCategory().getId() : null,
            item.getCategoryConfidence()
        );
    }
}
