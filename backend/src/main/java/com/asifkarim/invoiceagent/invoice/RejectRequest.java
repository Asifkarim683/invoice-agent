package com.asifkarim.invoiceagent.invoice;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record RejectRequest(
    @NotBlank(message = "Rejection reason is required.")
    @Size(min = 5, max = 255, message = "Rejection reason must be between 5 and 255 characters.")
    String reason
) {
}
