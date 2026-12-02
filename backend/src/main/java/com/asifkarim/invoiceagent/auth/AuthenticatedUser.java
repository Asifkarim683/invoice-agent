package com.asifkarim.invoiceagent.auth;

import com.asifkarim.invoiceagent.user.UserRole;

public record AuthenticatedUser(
    String id,
    String email,
    UserRole role
) {
}
