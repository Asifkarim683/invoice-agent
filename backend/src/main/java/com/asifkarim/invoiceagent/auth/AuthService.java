package com.asifkarim.invoiceagent.auth;

import com.asifkarim.invoiceagent.audit.AuditActorType;
import com.asifkarim.invoiceagent.audit.AuditService;
import com.asifkarim.invoiceagent.common.ApiException;
import com.asifkarim.invoiceagent.config.AppSecurityProperties;
import com.asifkarim.invoiceagent.user.User;
import com.asifkarim.invoiceagent.user.UserDto;
import com.asifkarim.invoiceagent.user.UserRepository;
import com.asifkarim.invoiceagent.user.UserRole;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseCookie;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;

@Service
public class AuthService {

    public static final String REFRESH_COOKIE_NAME = "refresh_token";
    private static final String REFRESH_COOKIE_PATH = "/api/v1/auth";
    private static final int REFRESH_TOKEN_BYTES = 48;

    private final UserRepository userRepository;
    private final RefreshTokenRepository refreshTokenRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final AuditService auditService;
    private final AppSecurityProperties securityProperties;
    private final SecureRandom secureRandom = new SecureRandom();
    private final String dummyPasswordHash;

    public AuthService(
        UserRepository userRepository,
        RefreshTokenRepository refreshTokenRepository,
        PasswordEncoder passwordEncoder,
        JwtService jwtService,
        AuditService auditService,
        AppSecurityProperties securityProperties
    ) {
        this.userRepository = userRepository;
        this.refreshTokenRepository = refreshTokenRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
        this.auditService = auditService;
        this.securityProperties = securityProperties;
        this.dummyPasswordHash = passwordEncoder.encode("constant-time-dummy-password-value");
    }

    public record AuthTokensResult(TokenResponse body, ResponseCookie refreshCookie) {
    }

    @Transactional
    public void register(RegisterRequest request, String ipAddress) {
        String email = normalizeEmail(request.email());
        if (userRepository.existsByEmailIgnoreCase(email)) {
            throw new ApiException(
                HttpStatus.BAD_REQUEST,
                "REGISTRATION_FAILED",
                "Could not create account with these details."
            );
        }

        User user = new User();
        user.setFullName(request.fullName().trim());
        user.setEmail(email);
        user.setPasswordHash(passwordEncoder.encode(request.password()));
        user.setRole(UserRole.USER);
        user.setActive(true);
        user = userRepository.save(user);

        auditService.record(
            AuditActorType.USER,
            user.getId(),
            "USER_REGISTERED",
            "user",
            user.getId(),
            Map.of("role", UserRole.USER.name()),
            ipAddress
        );
    }

    @Transactional(noRollbackFor = ApiException.class)
    public AuthTokensResult login(LoginRequest request, String ipAddress) {
        String email = normalizeEmail(request.email());
        User user = userRepository.findByEmailIgnoreCase(email).orElse(null);

        if (user == null) {
            passwordEncoder.matches(request.password(), dummyPasswordHash);
            auditService.record(
                AuditActorType.SYSTEM,
                null,
                "LOGIN_FAILED",
                "user",
                null,
                Map.of("reason", "INVALID_CREDENTIALS"),
                ipAddress
            );
            throw invalidCredentials();
        }

        Instant now = Instant.now();
        if (user.getLockedUntil() != null) {
            if (user.getLockedUntil().isAfter(now)) {
                auditService.record(
                    AuditActorType.USER,
                    user.getId(),
                    "LOGIN_BLOCKED_LOCKED",
                    "user",
                    user.getId(),
                    null,
                    ipAddress
                );
                throw accountLocked();
            }
            user.setFailedLoginCount(0);
            user.setLockedUntil(null);
        }

        if (!user.isActive()) {
            passwordEncoder.matches(request.password(), dummyPasswordHash);
            auditService.record(
                AuditActorType.USER,
                user.getId(),
                "LOGIN_FAILED",
                "user",
                user.getId(),
                Map.of("reason", "INACTIVE"),
                ipAddress
            );
            throw invalidCredentials();
        }

        if (!passwordEncoder.matches(request.password(), user.getPasswordHash())) {
            int maxAttempts = securityProperties.maxFailedAttempts() > 0 ? securityProperties.maxFailedAttempts() : 5;
            long lockMinutes = securityProperties.lockMinutes() > 0 ? securityProperties.lockMinutes() : 15;

            int attempts = user.getFailedLoginCount() + 1;
            user.setFailedLoginCount(attempts);
            if (attempts >= maxAttempts) {
                user.setLockedUntil(now.plus(lockMinutes, ChronoUnit.MINUTES));
                userRepository.save(user);
                auditService.record(
                    AuditActorType.USER,
                    user.getId(),
                    "ACCOUNT_LOCKED",
                    "user",
                    user.getId(),
                    Map.of("failedAttempts", attempts),
                    ipAddress
                );
                throw accountLocked();
            }

            userRepository.save(user);
            auditService.record(
                AuditActorType.USER,
                user.getId(),
                "LOGIN_FAILED",
                "user",
                user.getId(),
                Map.of("failedAttempts", attempts),
                ipAddress
            );
            throw invalidCredentials();
        }

        user.setFailedLoginCount(0);
        user.setLockedUntil(null);
        user = userRepository.save(user);

        AuthTokensResult result = issueTokensForUser(user, now);
        auditService.record(
            AuditActorType.USER,
            user.getId(),
            "LOGIN_SUCCEEDED",
            "user",
            user.getId(),
            null,
            ipAddress
        );
        return result;
    }

    @Transactional(noRollbackFor = ApiException.class)
    public AuthTokensResult refresh(String rawRefreshToken, String ipAddress) {
        if (rawRefreshToken == null || rawRefreshToken.isBlank()) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_REFRESH_TOKEN", "Session has expired.");
        }

        String tokenHash = sha256Hex(rawRefreshToken);
        RefreshToken existing = refreshTokenRepository.findByTokenHash(tokenHash).orElse(null);
        if (existing == null) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_REFRESH_TOKEN", "Session has expired.");
        }

        Instant now = Instant.now();
        User user = existing.getUser();

        if (existing.getRevokedAt() != null) {
            revokeAllActiveTokens(user.getId(), now);
            auditService.record(
                AuditActorType.USER,
                user.getId(),
                "REFRESH_TOKEN_REUSE_DETECTED",
                "user",
                user.getId(),
                null,
                ipAddress
            );
            throw new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_REFRESH_TOKEN", "Session has expired.");
        }

        if (existing.getExpiresAt().isBefore(now) || !user.isActive()
            || (user.getLockedUntil() != null && user.getLockedUntil().isAfter(now))) {
            existing.setRevokedAt(now);
            refreshTokenRepository.save(existing);
            throw new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_REFRESH_TOKEN", "Session has expired.");
        }

        existing.setRevokedAt(now);
        refreshTokenRepository.save(existing);

        AuthTokensResult result = issueTokensForUser(user, now);
        auditService.record(
            AuditActorType.USER,
            user.getId(),
            "TOKEN_REFRESHED",
            "user",
            user.getId(),
            null,
            ipAddress
        );
        return result;
    }

    @Transactional
    public ResponseCookie logout(String rawRefreshToken, String userId, String ipAddress) {
        Instant now = Instant.now();
        if (rawRefreshToken != null && !rawRefreshToken.isBlank()) {
            refreshTokenRepository.findByTokenHash(sha256Hex(rawRefreshToken)).ifPresent(token -> {
                if (token.getRevokedAt() == null) {
                    token.setRevokedAt(now);
                    refreshTokenRepository.save(token);
                }
            });
        }
        if (userId != null) {
            revokeAllActiveTokens(userId, now);
            auditService.record(
                AuditActorType.USER,
                userId,
                "LOGOUT",
                "user",
                userId,
                null,
                ipAddress
            );
        }
        return clearRefreshCookie();
    }

    public ResponseCookie clearRefreshCookie() {
        boolean secure = securityProperties.cookieSecure();
        return ResponseCookie.from(REFRESH_COOKIE_NAME, "")
            .httpOnly(true)
            .secure(secure)
            .sameSite(secure ? "None" : "Strict")
            .path(REFRESH_COOKIE_PATH)
            .maxAge(0)
            .build();
    }

    private AuthTokensResult issueTokensForUser(User user, Instant now) {
        String accessToken = jwtService.issueAccessToken(user, now);
        String rawRefreshToken = generateOpaqueToken();
        long refreshDays = securityProperties.refreshTtlDays() > 0 ? securityProperties.refreshTtlDays() : 7;

        RefreshToken entity = new RefreshToken();
        entity.setUser(user);
        entity.setTokenHash(sha256Hex(rawRefreshToken));
        entity.setExpiresAt(now.plus(refreshDays, ChronoUnit.DAYS));
        refreshTokenRepository.save(entity);

        boolean secure = securityProperties.cookieSecure();
        ResponseCookie cookie = ResponseCookie.from(REFRESH_COOKIE_NAME, rawRefreshToken)
            .httpOnly(true)
            .secure(secure)
            .sameSite(secure ? "None" : "Strict")
            .path(REFRESH_COOKIE_PATH)
            .maxAge(Duration.ofDays(refreshDays))
            .build();

        TokenResponse body = new TokenResponse(accessToken, jwtService.accessTokenTtlSeconds(), UserDto.from(user));
        return new AuthTokensResult(body, cookie);
    }

    private void revokeAllActiveTokens(String userId, Instant now) {
        List<RefreshToken> active = refreshTokenRepository.findAllByUserIdAndRevokedAtIsNull(userId);
        if (!active.isEmpty()) {
            for (RefreshToken token : active) {
                token.setRevokedAt(now);
            }
            refreshTokenRepository.saveAll(active);
        }
    }

    private String generateOpaqueToken() {
        byte[] bytes = new byte[REFRESH_TOKEN_BYTES];
        secureRandom.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    static String sha256Hex(String rawToken) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(rawToken.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }

    private static String normalizeEmail(String email) {
        return email.trim().toLowerCase(Locale.ROOT);
    }

    private static ApiException invalidCredentials() {
        return new ApiException(HttpStatus.UNAUTHORIZED, "AUTH_FAILED", "Email or password is incorrect.");
    }

    private static ApiException accountLocked() {
        return new ApiException(
            HttpStatus.LOCKED,
            "ACCOUNT_LOCKED",
            "Too many attempts. Try again in 15 minutes."
        );
    }
}
