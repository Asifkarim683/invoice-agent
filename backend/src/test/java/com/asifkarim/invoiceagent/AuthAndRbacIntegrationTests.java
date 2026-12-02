package com.asifkarim.invoiceagent;

import com.asifkarim.invoiceagent.audit.AuditLog;
import com.asifkarim.invoiceagent.audit.AuditLogRepository;
import com.asifkarim.invoiceagent.auth.JwtService;
import com.asifkarim.invoiceagent.auth.RefreshToken;
import com.asifkarim.invoiceagent.auth.RefreshTokenRepository;
import com.asifkarim.invoiceagent.user.User;
import com.asifkarim.invoiceagent.user.UserRepository;
import com.asifkarim.invoiceagent.user.UserRole;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(
    properties = {
        "app.security.jwt-secret=integration-test-jwt-secret-at-least-32-bytes",
        "app.cors.allowed-origin=http://localhost:5173"
    }
)
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "MYSQL_TEST_ENABLED", matches = "true")
class AuthAndRbacIntegrationTests {

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private ObjectMapper objectMapper;
    @Autowired
    private UserRepository userRepository;
    @Autowired
    private RefreshTokenRepository refreshTokenRepository;
    @Autowired
    private AuditLogRepository auditLogRepository;
    @Autowired
    private PasswordEncoder passwordEncoder;
    @Autowired
    private JwtService jwtService;

    private String uniqueEmail(String prefix) {
        return prefix + "-" + UUID.randomUUID().toString().substring(0, 8) + "@example.com";
    }

    private User createSeededUser(String email, String rawPassword, UserRole role) {
        User u = new User();
        u.setEmail(email);
        u.setFullName("Test " + role.name());
        u.setPasswordHash(passwordEncoder.encode(rawPassword));
        u.setRole(role);
        u.setActive(true);
        return userRepository.saveAndFlush(u);
    }

    private MvcResult performLogin(String email, String password) throws Exception {
        return mockMvc.perform(post("/api/v1/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(java.util.Map.of(
                    "email", email,
                    "password", password
                ))))
            .andReturn();
    }

    @Test
    void registerLoginMeRefreshReuseAndLogoutLifecycle() throws Exception {
        String email = uniqueEmail("uploader");
        String password = "StrongPassword#2026";

        // AUTH-02: reject password under 10 chars
        mockMvc.perform(post("/api/v1/auth/register")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(java.util.Map.of(
                    "fullName", "Alice Uploader",
                    "email", email,
                    "password", "short"
                ))))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
            .andExpect(jsonPath("$.traceId").isNotEmpty());

        // AUTH-01: register valid user
        mockMvc.perform(post("/api/v1/auth/register")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(java.util.Map.of(
                    "fullName", "Alice Uploader",
                    "email", email.toUpperCase(),
                    "password", password
                ))))
            .andExpect(status().isCreated());

        User savedUser = userRepository.findByEmailIgnoreCase(email).orElseThrow();
        assertThat(savedUser.getEmail()).isEqualTo(email);
        assertThat(savedUser.getRole()).isEqualTo(UserRole.USER);
        assertThat(savedUser.getPasswordHash()).startsWith("$2");

        // AUTH-03: duplicate email returns generic 400
        mockMvc.perform(post("/api/v1/auth/register")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(java.util.Map.of(
                    "fullName", "Alice Duplicate",
                    "email", email,
                    "password", password
                ))))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.message").value("Could not create account with these details."));

        // AUTH-05 & AUTH-06: wrong password and unknown email produce identical generic 401
        mockMvc.perform(post("/api/v1/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(java.util.Map.of(
                    "email", email,
                    "password", "WrongPassword123!"
                ))))
            .andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.message").value("Email or password is incorrect."));

        mockMvc.perform(post("/api/v1/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(java.util.Map.of(
                    "email", uniqueEmail("unknown"),
                    "password", "WrongPassword123!"
                ))))
            .andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.message").value("Email or password is incorrect."));

        // AUTH-04: successful login
        MvcResult loginRes = performLogin(email, password);
        assertThat(loginRes.getResponse().getStatus()).isEqualTo(200);
        String setCookie = loginRes.getResponse().getHeader(HttpHeaders.SET_COOKIE);
        assertThat(setCookie).contains("refresh_token=").contains("HttpOnly").contains("SameSite=Strict");

        JsonNode loginJson = objectMapper.readTree(loginRes.getResponse().getContentAsString());
        String accessToken = loginJson.get("accessToken").asText();
        Cookie firstRefreshCookie = loginRes.getResponse().getCookie("refresh_token");
        assertThat(firstRefreshCookie).isNotNull();

        // /auth/me works with Bearer token
        mockMvc.perform(get("/api/v1/auth/me")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.email").value(email))
            .andExpect(jsonPath("$.role").value("USER"));

        // Cross-origin refresh blocked
        mockMvc.perform(post("/api/v1/auth/refresh")
                .header(HttpHeaders.ORIGIN, "https://evil.example")
                .cookie(firstRefreshCookie))
            .andExpect(status().isForbidden());

        // AUTH-08: valid refresh rotates token
        MvcResult refreshRes = mockMvc.perform(post("/api/v1/auth/refresh")
                .header(HttpHeaders.ORIGIN, "http://localhost:5173")
                .cookie(firstRefreshCookie))
            .andExpect(status().isOk())
            .andReturn();
        Cookie secondRefreshCookie = refreshRes.getResponse().getCookie("refresh_token");
        assertThat(secondRefreshCookie).isNotNull();
        assertThat(secondRefreshCookie.getValue()).isNotEqualTo(firstRefreshCookie.getValue());
        String refreshedAccessToken = objectMapper.readTree(refreshRes.getResponse().getContentAsString())
            .get("accessToken").asText();

        // AUTH-09: reusing old refresh token rejects and revokes all active tokens for user
        mockMvc.perform(post("/api/v1/auth/refresh")
                .header(HttpHeaders.ORIGIN, "http://localhost:5173")
                .cookie(firstRefreshCookie))
            .andExpect(status().isUnauthorized());

        List<RefreshToken> remainingActive = refreshTokenRepository.findAllByUserIdAndRevokedAtIsNull(savedUser.getId());
        assertThat(remainingActive).isEmpty();

        // Re-login and logout (AUTH-10)
        MvcResult login2 = performLogin(email, password);
        Cookie cookie2 = login2.getResponse().getCookie("refresh_token");
        String token2 = objectMapper.readTree(login2.getResponse().getContentAsString()).get("accessToken").asText();
        mockMvc.perform(post("/api/v1/auth/logout")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token2)
                .cookie(cookie2))
            .andExpect(status().isNoContent())
            .andExpect(header().string(HttpHeaders.SET_COOKIE, org.hamcrest.Matchers.containsString("Max-Age=0")));

        mockMvc.perform(post("/api/v1/auth/refresh")
                .header(HttpHeaders.ORIGIN, "http://localhost:5173")
                .cookie(cookie2))
            .andExpect(status().isUnauthorized());

        // Logout even without Bearer access token (expired access token case) still revokes and clears cookie
        MvcResult login3 = performLogin(email, password);
        Cookie cookie3 = login3.getResponse().getCookie("refresh_token");
        mockMvc.perform(post("/api/v1/auth/logout").cookie(cookie3))
            .andExpect(status().isNoContent())
            .andExpect(header().string(HttpHeaders.SET_COOKIE, org.hamcrest.Matchers.containsString("Max-Age=0")));
        mockMvc.perform(post("/api/v1/auth/refresh")
                .header(HttpHeaders.ORIGIN, "http://localhost:5173")
                .cookie(cookie3))
            .andExpect(status().isUnauthorized());

        assertThat(refreshedAccessToken).isNotBlank();
        userRepository.delete(savedUser);
    }

    @Test
    void accountLocksAfterFiveFailedLoginsAndWritesAuditEntry() throws Exception {
        String email = uniqueEmail("lockout");
        String password = "LockoutPassword#2026";
        User user = createSeededUser(email, password, UserRole.USER);

        for (int i = 0; i < 4; i++) {
            mockMvc.perform(post("/api/v1/auth/login")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(objectMapper.writeValueAsString(java.util.Map.of(
                        "email", email,
                        "password", "WrongPassword!"
                    ))))
                .andExpect(status().isUnauthorized());
        }

        // 5th failure locks account (423)
        mockMvc.perform(post("/api/v1/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(java.util.Map.of(
                    "email", email,
                    "password", "WrongPassword!"
                ))))
            .andExpect(status().isLocked())
            .andExpect(jsonPath("$.code").value("ACCOUNT_LOCKED"));

        // Even correct password is blocked while locked
        mockMvc.perform(post("/api/v1/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(java.util.Map.of(
                    "email", email,
                    "password", password
                ))))
            .andExpect(status().isLocked());

        List<AuditLog> latestAudit = auditLogRepository
            .findAll(PageRequest.of(0, 20, Sort.by(Sort.Direction.DESC, "id")))
            .getContent();
        assertThat(latestAudit).anyMatch(entry ->
            "ACCOUNT_LOCKED".equals(entry.getAction()) && user.getId().equals(entry.getEntityId()));

        userRepository.delete(user);
    }

    @Test
    void roleAccessControlUnauthenticatedTokensAndAdminSelfModificationRules() throws Exception {
        String pass = "RbacPassword#2026";
        User regular = createSeededUser(uniqueEmail("user"), pass, UserRole.USER);
        User reviewer = createSeededUser(uniqueEmail("reviewer"), pass, UserRole.REVIEWER);
        User admin = createSeededUser(uniqueEmail("admin"), pass, UserRole.ADMIN);

        String userToken = jwtService.issueAccessToken(regular);
        String reviewerToken = jwtService.issueAccessToken(reviewer);
        String adminToken = jwtService.issueAccessToken(admin);

        // RBAC-08: missing token -> 401
        mockMvc.perform(get("/api/v1/auth/me")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/admin/users")).andExpect(status().isUnauthorized());

        // RBAC-09: tampered & expired token -> 401
        mockMvc.perform(get("/api/v1/auth/me")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken + "tamper"))
            .andExpect(status().isUnauthorized());

        String expiredToken = jwtService.issueAccessToken(regular, Instant.now().minus(30, ChronoUnit.MINUTES));
        mockMvc.perform(get("/api/v1/auth/me")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + expiredToken))
            .andExpect(status().isUnauthorized());

        // RBAC-02 & RBAC-05: USER and REVIEWER cannot access admin endpoints -> 403
        mockMvc.perform(get("/api/v1/admin/users")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.code").value("ACCESS_DENIED"));

        mockMvc.perform(get("/api/v1/admin/users")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + reviewerToken))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.code").value("ACCESS_DENIED"));

        // SEC-09: CORS request from unauthorized origin blocked
        mockMvc.perform(get("/api/v1/auth/me")
                .header(HttpHeaders.ORIGIN, "https://evil.example")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken))
            .andExpect(status().isForbidden());

        // RBAC-07: ADMIN cannot demote or deactivate themselves
        mockMvc.perform(patch("/api/v1/admin/users/" + admin.getId())
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(java.util.Map.of(
                    "role", "USER",
                    "isActive", false
                ))))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("SELF_MODIFICATION_NOT_ALLOWED"));

        // RBAC-06: ADMIN changes user's role and deactivates user
        mockMvc.perform(patch("/api/v1/admin/users/" + regular.getId())
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(java.util.Map.of(
                    "role", "REVIEWER",
                    "isActive", false
                ))))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.role").value("REVIEWER"))
            .andExpect(jsonPath("$.isActive").value(false));

        // Deactivated user's token is immediately rejected
        mockMvc.perform(get("/api/v1/auth/me")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken))
            .andExpect(status().isUnauthorized());

        List<AuditLog> latestAudit = auditLogRepository
            .findAll(PageRequest.of(0, 20, Sort.by(Sort.Direction.DESC, "id")))
            .getContent();
        assertThat(latestAudit).anyMatch(entry ->
            "ROLE_CHANGED".equals(entry.getAction()) && regular.getId().equals(entry.getEntityId()));

        userRepository.delete(regular);
        userRepository.delete(reviewer);
        userRepository.delete(admin);
    }
}
