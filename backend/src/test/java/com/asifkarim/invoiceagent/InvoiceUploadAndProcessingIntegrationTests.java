package com.asifkarim.invoiceagent;

import com.asifkarim.invoiceagent.agent.AgentCategorizeResult;
import com.asifkarim.invoiceagent.agent.AgentClient;
import com.asifkarim.invoiceagent.agent.AgentClientException;
import com.asifkarim.invoiceagent.agent.AgentExtractResult;
import com.asifkarim.invoiceagent.agent.AgentRun;
import com.asifkarim.invoiceagent.agent.AgentRunRepository;
import com.asifkarim.invoiceagent.agent.AgentRunStatus;
import com.asifkarim.invoiceagent.agent.AgentValidateResult;
import com.asifkarim.invoiceagent.auth.JwtService;
import com.asifkarim.invoiceagent.invoice.Invoice;
import com.asifkarim.invoiceagent.invoice.InvoiceRecoveryRunner;
import com.asifkarim.invoiceagent.invoice.InvoiceRepository;
import com.asifkarim.invoiceagent.invoice.InvoiceStatus;
import com.asifkarim.invoiceagent.user.User;
import com.asifkarim.invoiceagent.user.UserRepository;
import com.asifkarim.invoiceagent.user.UserRole;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(
    properties = {
        "app.security.jwt-secret=phase4-integration-jwt-secret-at-least-32-bytes",
        "app.storage.max-upload-mb=1",
        "app.storage.max-files-per-batch=10"
    }
)
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "MYSQL_TEST_ENABLED", matches = "true")
class InvoiceUploadAndProcessingIntegrationTests {

    @TempDir
    static Path tempStorageDir;

    @DynamicPropertySource
    static void registerStorageDir(DynamicPropertyRegistry registry) {
        registry.add("app.storage.upload-dir", () -> tempStorageDir.toString());
    }

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private ObjectMapper objectMapper;
    @Autowired
    private UserRepository userRepository;
    @Autowired
    private InvoiceRepository invoiceRepository;
    @Autowired
    private AgentRunRepository agentRunRepository;
    @Autowired
    private InvoiceRecoveryRunner recoveryRunner;
    @Autowired
    private PasswordEncoder passwordEncoder;
    @Autowired
    private JwtService jwtService;
    @Autowired
    private JdbcTemplate jdbcTemplate;

    @MockitoBean
    private AgentClient agentClient;

    private User createUser(UserRole role) {
        User user = new User();
        user.setEmail(role.name().toLowerCase() + "-" + UUID.randomUUID().toString().substring(0, 8) + "@example.com");
        user.setFullName("Test " + role.name());
        user.setPasswordHash(passwordEncoder.encode("Phase4Password#2026"));
        user.setRole(role);
        user.setActive(true);
        return userRepository.saveAndFlush(user);
    }

    private InvoiceStatus awaitProcessingFinish(String invoiceId) throws Exception {
        for (int i = 0; i < 40; i++) {
            Invoice inv = invoiceRepository.findById(invoiceId).orElseThrow();
            if (inv.getStatus() != InvoiceStatus.PROCESSING) {
                return inv.getStatus();
            }
            Thread.sleep(100);
        }
        return invoiceRepository.findById(invoiceId).orElseThrow().getStatus();
    }

    @Test
    void uploadValidAndSpoofedFilesStoresExtractedDataEnforcesOwnershipAndAllowsAuthorizedDownload() throws Exception {
        User owner = createUser(UserRole.USER);
        User otherUser = createUser(UserRole.USER);
        User reviewer = createUser(UserRole.REVIEWER);
        User admin = createUser(UserRole.ADMIN);

        String ownerToken = jwtService.issueAccessToken(owner);
        String otherToken = jwtService.issueAccessToken(otherUser);
        String reviewerToken = jwtService.issueAccessToken(reviewer);
        String adminToken = jwtService.issueAccessToken(admin);

        AgentExtractResult mockExtracted = new AgentExtractResult(
            "Northwind Cloud Systems Inc.",
            "INV-2026-4001",
            "2026-03-01",
            "2026-03-31",
            "USD",
            new BigDecimal("100.00"),
            new BigDecimal("10.00"),
            new BigDecimal("110.00"),
            List.of(new AgentExtractResult.AgentLineItem(
                1,
                "Cloud Server Hosting",
                new BigDecimal("1.000"),
                new BigDecimal("100.00"),
                new BigDecimal("100.00")
            )),
            Map.of("vendor_name", new BigDecimal("0.98")),
            new BigDecimal("0.950"),
            "pdf_text",
            "gemini-3.5-flash-lite"
        );
        when(agentClient.extract(any(), anyString(), anyString())).thenReturn(mockExtracted);
        when(agentClient.categorize(any())).thenReturn(new AgentCategorizeResult(
            List.of(new AgentCategorizeResult.CategorizedItem(1, "Software and Subscriptions", new BigDecimal("0.94"))),
            "gemini-3.5-flash-lite"
        ));
        when(agentClient.validate(any())).thenReturn(new AgentValidateResult(List.of(), "gemini-3.5-flash-lite"));

        byte[] pdfBytes = "%PDF-1.7\nNorthwind Invoice INV-2026-4001".getBytes();
        MockMultipartFile validPdf = new MockMultipartFile("files", "../../path/inv.pdf", "application/pdf", pdfBytes);
        MockMultipartFile spoofedExe = new MockMultipartFile("files", "virus.pdf", "application/pdf", "MZ\u0090\u0000".getBytes());

        MvcResult uploadRes = mockMvc.perform(multipart("/api/v1/invoices")
                .file(validPdf)
                .file(spoofedExe)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerToken))
            .andExpect(status().isMultiStatus())
            .andReturn();

        JsonNode results = objectMapper.readTree(uploadRes.getResponse().getContentAsString());
        assertThat(results).hasSize(2);
        assertThat(results.get(0).get("accepted").asBoolean()).isTrue();
        assertThat(results.get(0).get("filename").asText()).isEqualTo("inv.pdf");
        assertThat(results.get(1).get("accepted").asBoolean()).isFalse();

        String invoiceId = results.get(0).get("invoiceId").asText();
        InvoiceStatus finalStatus = awaitProcessingFinish(invoiceId);
        assertThat(finalStatus).isEqualTo(InvoiceStatus.AUTO_APPROVED);

        // Owner sees detail with extracted fields
        mockMvc.perform(get("/api/v1/invoices/" + invoiceId)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerToken))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.vendorName").value("Northwind Cloud Systems Inc."))
            .andExpect(jsonPath("$.invoiceNumber").value("INV-2026-4001"))
            .andExpect(jsonPath("$.totalAmount").value(110.0))
            .andExpect(jsonPath("$.lineItems[0].description").value("Cloud Server Hosting"));

        // UPL-09: file endpoint requires auth -> 401
        mockMvc.perform(get("/api/v1/invoices/" + invoiceId + "/file"))
            .andExpect(status().isUnauthorized());

        // Owner downloads file -> 200 with nosniff + inline disposition
        mockMvc.perform(get("/api/v1/invoices/" + invoiceId + "/file")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerToken))
            .andExpect(status().isOk())
            .andExpect(header().string("X-Content-Type-Options", "nosniff"))
            .andExpect(header().string(HttpHeaders.CONTENT_DISPOSITION, org.hamcrest.Matchers.containsString("inline")))
            .andExpect(content().bytes(pdfBytes));

        // RBAC-03: other USER receives 404 (not 403)
        mockMvc.perform(get("/api/v1/invoices/" + invoiceId)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + otherToken))
            .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/v1/invoices/" + invoiceId + "/file")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + otherToken))
            .andExpect(status().isNotFound());

        // REVIEWER can view and list
        mockMvc.perform(get("/api/v1/invoices?q=Northwind")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + reviewerToken))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.content[0].id").value(invoiceId));

        // Non-admin cannot delete -> 403; ADMIN deletes -> 204
        mockMvc.perform(delete("/api/v1/invoices/" + invoiceId)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + reviewerToken))
            .andExpect(status().isForbidden());
        mockMvc.perform(delete("/api/v1/invoices/" + invoiceId)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
            .andExpect(status().isNoContent());

        userRepository.deleteAll(List.of(owner, otherUser, reviewer, admin));
    }

    @Test
    void rejectsExcessBatchSizeHandlesAgentOutageAsFailedAndRecoversStuckInvoices() throws Exception {
        User owner = createUser(UserRole.USER);
        User admin = createUser(UserRole.ADMIN);
        String ownerToken = jwtService.issueAccessToken(owner);
        String adminToken = jwtService.issueAccessToken(admin);

        // UPL-05: 11 files in one batch rejected with 400
        MockMultipartHttpServletRequestBuilder batch11 = multipart("/api/v1/invoices");
        for (int i = 0; i < 11; i++) {
            batch11.file(new MockMultipartFile("files", "f" + i + ".pdf", "application/pdf", "%PDF-1.7\nok".getBytes()));
        }
        mockMvc.perform(batch11.header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerToken))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("BATCH_LIMIT_EXCEEDED"));

        // UPL-10: agent unreachable -> invoice becomes FAILED with generic message
        when(agentClient.extract(any(), anyString(), anyString()))
            .thenThrow(new AgentClientException("AGENT_UNREACHABLE", "Agent service unreachable.", true));

        MockMultipartFile validPng = new MockMultipartFile(
            "files",
            "scan.png",
            "image/png",
            new byte[]{(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n', 0, 0}
        );
        MvcResult failUpload = mockMvc.perform(multipart("/api/v1/invoices")
                .file(validPng)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerToken))
            .andExpect(status().isMultiStatus())
            .andReturn();

        String failedId = objectMapper.readTree(failUpload.getResponse().getContentAsString())
            .get(0).get("invoiceId").asText();
        assertThat(awaitProcessingFinish(failedId)).isEqualTo(InvoiceStatus.FAILED);

        List<AgentRun> runs = agentRunRepository.findAllByInvoiceIdOrderByCreatedAtAsc(failedId);
        assertThat(runs).hasSize(1);
        assertThat(runs.get(0).getStatus()).isEqualTo(AgentRunStatus.FAILED);
        assertThat(runs.get(0).getErrorCode()).isEqualTo("AGENT_UNREACHABLE");

        // Startup recovery: simulate an invoice stuck in PROCESSING for 15 minutes
        Invoice stuck = new Invoice();
        stuck.setUploadedBy(owner);
        stuck.setOriginalFilename("stuck.pdf");
        stuck.setStoredFilename(UUID.randomUUID() + ".pdf");
        stuck.setMimeType("application/pdf");
        stuck.setFileSizeBytes(128);
        stuck.setFileSha256("c".repeat(64));
        stuck.setStatus(InvoiceStatus.PROCESSING);
        stuck = invoiceRepository.saveAndFlush(stuck);
        jdbcTemplate.update(
            "UPDATE invoices SET updated_at = DATE_SUB(UTC_TIMESTAMP(3), INTERVAL 15 MINUTE) WHERE id = ?",
            stuck.getId()
        );

        int recovered = recoveryRunner.recoverStuckInvoices(Instant.now().minus(10, ChronoUnit.MINUTES));
        assertThat(recovered).isGreaterThanOrEqualTo(1);
        assertThat(invoiceRepository.findById(stuck.getId()).orElseThrow().getStatus())
            .isEqualTo(InvoiceStatus.FAILED);

        mockMvc.perform(delete("/api/v1/invoices/" + failedId)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
            .andExpect(status().isNoContent());
        mockMvc.perform(delete("/api/v1/invoices/" + stuck.getId())
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
            .andExpect(status().isNoContent());

        userRepository.deleteAll(List.of(owner, admin));
    }
}
