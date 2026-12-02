package com.asifkarim.invoiceagent.auth;

import com.asifkarim.invoiceagent.user.UserDto;

public record TokenResponse(
    String accessToken,
    long expiresInSeconds,
    UserDto user
) {
}
