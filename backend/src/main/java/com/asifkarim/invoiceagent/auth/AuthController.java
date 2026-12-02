package com.asifkarim.invoiceagent.auth;

import com.asifkarim.invoiceagent.audit.AuditService;
import com.asifkarim.invoiceagent.common.ApiException;
import com.asifkarim.invoiceagent.user.UserDto;
import com.asifkarim.invoiceagent.user.UserService;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Arrays;
import java.util.List;

@RestController
@RequestMapping("/api/v1/auth")
public class AuthController {

    private final AuthService authService;
    private final UserService userService;
    private final List<String> allowedOrigins;

    public AuthController(
        AuthService authService,
        UserService userService,
        @Value("${app.cors.allowed-origin:http://localhost:5173}") String allowedOrigin
    ) {
        this.authService = authService;
        this.userService = userService;
        this.allowedOrigins = Arrays.stream(allowedOrigin.split(","))
            .map(String::trim)
            .filter(s -> !s.isEmpty())
            .map(s -> s.replaceAll("/+$", ""))
            .toList();
    }

    @PostMapping("/register")
    public ResponseEntity<Void> register(
        @Valid @RequestBody RegisterRequest request,
        HttpServletRequest servletRequest
    ) {
        authService.register(request, AuditService.extractIp(servletRequest));
        return ResponseEntity.status(HttpStatus.CREATED).build();
    }

    @PostMapping("/login")
    public ResponseEntity<TokenResponse> login(
        @Valid @RequestBody LoginRequest request,
        HttpServletRequest servletRequest,
        HttpServletResponse servletResponse
    ) {
        AuthService.AuthTokensResult result = authService.login(request, AuditService.extractIp(servletRequest));
        servletResponse.addHeader(HttpHeaders.SET_COOKIE, result.refreshCookie().toString());
        return ResponseEntity.ok(result.body());
    }

    @PostMapping("/refresh")
    public ResponseEntity<TokenResponse> refresh(
        HttpServletRequest servletRequest,
        HttpServletResponse servletResponse
    ) {
        verifyAllowedOrigin(servletRequest);
        String rawRefreshToken = readRefreshCookie(servletRequest);
        try {
            AuthService.AuthTokensResult result = authService.refresh(
                rawRefreshToken,
                AuditService.extractIp(servletRequest)
            );
            servletResponse.addHeader(HttpHeaders.SET_COOKIE, result.refreshCookie().toString());
            return ResponseEntity.ok(result.body());
        } catch (ApiException ex) {
            servletResponse.addHeader(HttpHeaders.SET_COOKIE, authService.clearRefreshCookie().toString());
            throw ex;
        }
    }

    @PostMapping("/logout")
    public ResponseEntity<Void> logout(
        @AuthenticationPrincipal AuthenticatedUser currentUser,
        HttpServletRequest servletRequest,
        HttpServletResponse servletResponse
    ) {
        verifyAllowedOrigin(servletRequest);
        String rawRefreshToken = readRefreshCookie(servletRequest);
        String userId = currentUser != null ? currentUser.id() : null;
        var clearedCookie = authService.logout(rawRefreshToken, userId, AuditService.extractIp(servletRequest));
        servletResponse.addHeader(HttpHeaders.SET_COOKIE, clearedCookie.toString());
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/me")
    public UserDto me(@AuthenticationPrincipal AuthenticatedUser currentUser) {
        return userService.getProfile(currentUser.id());
    }

    private void verifyAllowedOrigin(HttpServletRequest request) {
        String origin = request.getHeader(HttpHeaders.ORIGIN);
        if (origin != null) {
            String normalized = origin.replaceAll("/+$", "");
            if (!allowedOrigins.contains(normalized)) {
                throw new ApiException(HttpStatus.FORBIDDEN, "ACCESS_DENIED", "Invalid request origin.");
            }
            return;
        }
        String referer = request.getHeader(HttpHeaders.REFERER);
        if (referer != null) {
            boolean matched = allowedOrigins.stream()
                .anyMatch(allowed -> referer.equals(allowed) || referer.startsWith(allowed + "/"));
            if (!matched) {
                throw new ApiException(HttpStatus.FORBIDDEN, "ACCESS_DENIED", "Invalid request origin.");
            }
        }
    }

    private static String readRefreshCookie(HttpServletRequest request) {
        Cookie[] cookies = request.getCookies();
        if (cookies == null) {
            return null;
        }
        for (Cookie cookie : cookies) {
            if (AuthService.REFRESH_COOKIE_NAME.equals(cookie.getName())) {
                return cookie.getValue();
            }
        }
        return null;
    }
}
