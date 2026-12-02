package com.asifkarim.invoiceagent;

import com.asifkarim.invoiceagent.auth.JwtService;
import com.asifkarim.invoiceagent.user.User;
import com.asifkarim.invoiceagent.user.UserRepository;
import com.asifkarim.invoiceagent.user.UserRole;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;

import java.util.UUID;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(
    properties = {
        "app.env=production",
        "app.security.jwt-secret=phase8-hardening-jwt-secret-at-least-32-bytes"
    }
)
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "MYSQL_TEST_ENABLED", matches = "true")
class HardeningAndSecurityTests {

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private UserRepository userRepository;
    @Autowired
    private PasswordEncoder passwordEncoder;
    @Autowired
    private JwtService jwtService;

    @Test
    void productionSecurityHeadersSqlInjectionMalformedInputAndActuatorAreHardened() throws Exception {
        User admin = new User();
        admin.setEmail("sec-" + UUID.randomUUID().toString().substring(0, 8) + "@example.com");
        admin.setFullName("Sec Admin");
        admin.setPasswordHash(passwordEncoder.encode("HardenedPass#2026"));
        admin.setRole(UserRole.ADMIN);
        admin.setActive(true);
        admin = userRepository.saveAndFlush(admin);

        try {
            String token = jwtService.issueAccessToken(admin);

            // SEC-07: Production security headers including HSTS, nosniff, frame DENY, referrer policy
            mockMvc.perform(get("/actuator/health").secure(true))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().string("X-Frame-Options", "DENY"))
                .andExpect(header().string("Referrer-Policy", "strict-origin-when-cross-origin"))
                .andExpect(header().string("Strict-Transport-Security", containsString("max-age=31536000")));

            // Only /actuator/health is exposed publicly; other actuator endpoints are blocked
            mockMvc.perform(get("/actuator/env"))
                .andExpect(status().isUnauthorized());

            // SEC-02: SQL-injection payload in search query and login handled safely without SQL error
            mockMvc.perform(get("/api/v1/invoices")
                    .param("q", "' OR '1'='1")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content").isArray());

            // SEC-03: Malformed JSON and unsupported Content-Type return generic 4xx with traceId and no stack trace
            mockMvc.perform(post("/api/v1/categories")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{not-valid-json"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"))
                .andExpect(jsonPath("$.traceId").isNotEmpty())
                .andExpect(content().string(not(containsString("Exception"))));

            mockMvc.perform(post("/api/v1/categories")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                    .contentType(MediaType.TEXT_PLAIN)
                    .content("name=Test"))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(jsonPath("$.code").value("UNSUPPORTED_MEDIA_TYPE"))
                .andExpect(jsonPath("$.traceId").isNotEmpty());

            // Type mismatch & missing param & 405 return structured 4xx instead of 500
            mockMvc.perform(get("/api/v1/invoices")
                    .param("status", "NOT_A_VALID_STATUS")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.traceId").isNotEmpty());

            mockMvc.perform(get("/api/v1/reports/export")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));

            // SEC-09: Disallowed CORS origin rejected
            mockMvc.perform(options("/api/v1/invoices")
                    .header(HttpHeaders.ORIGIN, "https://untrusted.example.com")
                    .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "GET"))
                .andExpect(status().isForbidden());
        } finally {
            userRepository.delete(admin);
        }
    }
}
