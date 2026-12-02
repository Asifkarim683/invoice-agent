package com.asifkarim.invoiceagent;

import com.asifkarim.invoiceagent.audit.AuditService;
import com.asifkarim.invoiceagent.auth.JwtService;
import com.asifkarim.invoiceagent.config.AppSecurityProperties;
import com.asifkarim.invoiceagent.config.SecurityConfig;
import com.asifkarim.invoiceagent.user.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.actuate.autoconfigure.security.servlet.ManagementWebSecurityAutoConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.autoconfigure.flyway.FlywayAutoConfiguration;
import org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration;
import org.springframework.boot.autoconfigure.orm.jpa.HibernateJpaAutoConfiguration;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(
    classes = HealthAndSecurityTests.TestApp.class,
    properties = {
        "app.security.jwt-secret=test-only-jwt-secret-key-at-least-32-bytes-long"
    }
)
@AutoConfigureMockMvc
class HealthAndSecurityTests {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private UserRepository userRepository;

    @MockitoBean
    private AuditService auditService;

    @Configuration
    @EnableAutoConfiguration(exclude = {
        DataSourceAutoConfiguration.class,
        HibernateJpaAutoConfiguration.class,
        FlywayAutoConfiguration.class,
        ManagementWebSecurityAutoConfiguration.class
    })
    @EnableConfigurationProperties(AppSecurityProperties.class)
    @Import({SecurityConfig.class, JwtService.class, StubHealthController.class})
    static class TestApp {
    }

    @RestController
    static class StubHealthController {
        @GetMapping("/actuator/health")
        String health() {
            return "{\"status\":\"UP\"}";
        }

        @GetMapping("/api/v1/protected-check")
        String protectedCheck() {
            return "ok";
        }
    }

    @Test
    void healthEndpointIsPermittedAndSetsSecurityHeaders() throws Exception {
        mockMvc.perform(get("/actuator/health"))
            .andExpect(status().isOk())
            .andExpect(header().string("X-Content-Type-Options", "nosniff"))
            .andExpect(header().string("X-Frame-Options", "DENY"));
    }

    @Test
    void protectedEndpointsReturn401WithErrorBodyWhenUnauthenticated() throws Exception {
        mockMvc.perform(get("/api/v1/protected-check"))
            .andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.code").value("UNAUTHORIZED"))
            .andExpect(jsonPath("$.traceId").isNotEmpty());
    }
}
