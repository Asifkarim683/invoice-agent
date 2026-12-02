package com.asifkarim.invoiceagent.user;

import java.time.Instant;

public record UserDto(
    String id,
    String fullName,
    String email,
    UserRole role,
    boolean isActive,
    Instant createdAt
) {
    public static UserDto from(User user) {
        return new UserDto(
            user.getId(),
            user.getFullName(),
            user.getEmail(),
            user.getRole(),
            user.isActive(),
            user.getCreatedAt()
        );
    }
}
