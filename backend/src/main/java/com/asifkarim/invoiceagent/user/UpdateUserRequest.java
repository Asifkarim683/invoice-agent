package com.asifkarim.invoiceagent.user;

public record UpdateUserRequest(
    UserRole role,
    Boolean isActive
) {
}
