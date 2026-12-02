package com.asifkarim.invoiceagent;

import com.asifkarim.invoiceagent.auth.AuthenticatedUser;
import com.asifkarim.invoiceagent.auth.JwtService;
import com.asifkarim.invoiceagent.config.AppSecurityProperties;
import com.asifkarim.invoiceagent.user.User;
import com.asifkarim.invoiceagent.user.UserRole;
import io.jsonwebtoken.ExpiredJwtException;
import io.jsonwebtoken.security.SignatureException;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.temporal.ChronoUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JwtServiceUnitTests {

    private static final String TEST_SECRET = "unit-test-jwt-secret-at-least-32-bytes-long";

    private JwtService createService(String secret, long ttlMinutes) {
        return new JwtService(new AppSecurityProperties(
            secret, ttlMinutes, 7, false, 5, 15, "", ""
        ));
    }

    private User sampleUser() {
        User user = new User();
        user.setId("11111111-1111-4111-8111-111111111111");
        user.setEmail("alice@example.com");
        user.setRole(UserRole.REVIEWER);
        return user;
    }

    @Test
    void issuesAndParsesValidAccessToken() {
        JwtService jwtService = createService(TEST_SECRET, 15);
        String token = jwtService.issueAccessToken(sampleUser());

        AuthenticatedUser parsed = jwtService.parseAccessToken(token);
        assertThat(parsed.id()).isEqualTo("11111111-1111-4111-8111-111111111111");
        assertThat(parsed.email()).isEqualTo("alice@example.com");
        assertThat(parsed.role()).isEqualTo(UserRole.REVIEWER);
    }

    @Test
    void rejectsExpiredToken() {
        JwtService jwtService = createService(TEST_SECRET, 15);
        Instant past = Instant.now().minus(30, ChronoUnit.MINUTES);
        String expiredToken = jwtService.issueAccessToken(sampleUser(), past);

        assertThatThrownBy(() -> jwtService.parseAccessToken(expiredToken))
            .isInstanceOf(ExpiredJwtException.class);
    }

    @Test
    void rejectsTamperedToken() {
        JwtService jwtService = createService(TEST_SECRET, 15);
        String token = jwtService.issueAccessToken(sampleUser());
        String tampered = token.substring(0, token.length() - 4) + "AAAA";

        assertThatThrownBy(() -> jwtService.parseAccessToken(tampered))
            .isInstanceOf(SignatureException.class);
    }

    @Test
    void rejectsShortSecret() {
        JwtService weakService = createService("too-short-secret", 15);
        assertThatThrownBy(() -> weakService.issueAccessToken(sampleUser()))
            .isInstanceOf(IllegalStateException.class)
            .hasMessageContaining("32 bytes");
    }
}
