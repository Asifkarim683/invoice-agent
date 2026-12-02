package com.asifkarim.invoiceagent.category;

public record CategoryDto(
    String id,
    String name,
    String description,
    boolean isActive
) {
    public static CategoryDto from(Category category) {
        return new CategoryDto(
            category.getId(),
            category.getName(),
            category.getDescription(),
            category.isActive()
        );
    }
}
