package com.asifkarim.invoiceagent.auth;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record LoginRequest(
    @NotBlank(message = "Email is required.")
    @Email(message = "Please enter a valid email address.")
    @Size(max = 255, message = "Email must be 255 characters or fewer.")
    String email,

    @NotBlank(message = "Password is required.")
    @Size(max = 128, message = "Password must be 128 characters or fewer.")
    String password
) {
}
