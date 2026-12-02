package com.asifkarim.invoiceagent.auth;

import com.asifkarim.invoiceagent.config.AppSecurityProperties;
import com.asifkarim.invoiceagent.user.User;
import com.asifkarim.invoiceagent.user.UserRole;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.springframework.stereotype.Service;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Date;
import java.util.UUID;

@Service
public class JwtService {

    private static final int MIN_SECRET_BYTES = 32;
    private final AppSecurityProperties securityProperties;

    public JwtService(AppSecurityProperties securityProperties) {
        this.securityProperties = securityProperties;
    }

    public String issueAccessToken(User user) {
        return issueAccessToken(user, Instant.now());
    }

    public String issueAccessToken(User user, Instant issuedAt) {
        long ttlMinutes = securityProperties.accessTtlMinutes() > 0 ? securityProperties.accessTtlMinutes() : 15;
        Instant expiresAt = issuedAt.plus(ttlMinutes, ChronoUnit.MINUTES);

        return Jwts.builder()
            .id(UUID.randomUUID().toString())
            .subject(user.getId())
            .claim("email", user.getEmail())
            .claim("role", user.getRole().name())
            .issuedAt(Date.from(issuedAt))
            .expiration(Date.from(expiresAt))
            .signWith(signingKey())
            .compact();
    }

    public AuthenticatedUser parseAccessToken(String token) {
        Claims claims = Jwts.parser()
            .verifyWith(signingKey())
            .build()
            .parseSignedClaims(token)
            .getPayload();

        String userId = claims.getSubject();
        String email = claims.get("email", String.class);
        String roleName = claims.get("role", String.class);
        if (userId == null || userId.isBlank() || roleName == null || roleName.isBlank()) {
            throw new IllegalArgumentException("Missing required token claims");
        }
        return new AuthenticatedUser(userId, email, UserRole.valueOf(roleName));
    }

    public long accessTokenTtlSeconds() {
        long ttlMinutes = securityProperties.accessTtlMinutes() > 0 ? securityProperties.accessTtlMinutes() : 15;
        return ttlMinutes * 60L;
    }

    private SecretKey signingKey() {
        String secret = securityProperties.jwtSecret();
        if (secret == null || secret.isBlank()) {
            throw new IllegalStateException("JWT_SECRET is not configured");
        }
        byte[] keyBytes = secret.getBytes(StandardCharsets.UTF_8);
        if (keyBytes.length < MIN_SECRET_BYTES) {
            throw new IllegalStateException("JWT_SECRET must be at least 32 bytes");
        }
        return Keys.hmacShaKeyFor(keyBytes);
    }
}
