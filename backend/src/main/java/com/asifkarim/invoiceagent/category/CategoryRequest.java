package com.asifkarim.invoiceagent.category;

import jakarta.validation.constraints.Size;

public record CategoryRequest(
    @Size(min = 2, max = 60, message = "Category name must be between 2 and 60 characters.") String name,
    @Size(max = 255, message = "Description cannot exceed 255 characters.") String description,
    Boolean isActive
) {
}
