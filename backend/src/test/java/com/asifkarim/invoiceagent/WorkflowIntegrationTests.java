package com.asifkarim.invoiceagent;

import com.asifkarim.invoiceagent.agent.AgentCategorizeResult;
import com.asifkarim.invoiceagent.agent.AgentClient;
import com.asifkarim.invoiceagent.agent.AgentExtractResult;
import com.asifkarim.invoiceagent.agent.AgentValidateResult;
import com.asifkarim.invoiceagent.auth.JwtService;
import com.asifkarim.invoiceagent.category.Category;
import com.asifkarim.invoiceagent.category.CategoryRepository;
import com.asifkarim.invoiceagent.invoice.Correction;
import com.asifkarim.invoiceagent.invoice.CorrectionRepository;
import com.asifkarim.invoiceagent.invoice.Invoice;
import com.asifkarim.invoiceagent.invoice.InvoiceRepository;
import com.asifkarim.invoiceagent.invoice.InvoiceStatus;
import com.asifkarim.invoiceagent.invoice.ValidationSeverity;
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
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.math.BigDecimal;
import java.nio.file.Path;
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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(
    properties = {
        "app.security.jwt-secret=phase5-workflow-jwt-secret-at-least-32-bytes",
        "app.workflow.auto-approve-enabled=true",
        "app.workflow.confidence-threshold=0.90"
    }
)
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "MYSQL_TEST_ENABLED", matches = "true")
class WorkflowIntegrationTests {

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
    private CategoryRepository categoryRepository;
    @Autowired
    private InvoiceRepository invoiceRepository;
    @Autowired
    private CorrectionRepository correctionRepository;
    @Autowired
    private PasswordEncoder passwordEncoder;
    @Autowired
    private JwtService jwtService;

    @MockitoBean
    private AgentClient agentClient;

    private User createUser(UserRole role) {
        User u = new User();
        u.setEmail(role.name().toLowerCase() + "-wf-" + UUID.randomUUID().toString().substring(0, 8) + "@example.com");
        u.setFullName("WF " + role.name());
        u.setPasswordHash(passwordEncoder.encode("WorkflowPass#2026"));
        u.setRole(role);
        u.setActive(true);
        return userRepository.saveAndFlush(u);
    }

    private InvoiceStatus awaitFinish(String invoiceId) throws Exception {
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
    void fullReviewWorkflowCorrectionsValidationApproveRejectReprocessAndSegregationOfDuties() throws Exception {
        String runTag = UUID.randomUUID().toString().substring(0, 8);
        User uploader = createUser(UserRole.USER);
        User reviewer = createUser(UserRole.REVIEWER);
        User admin = createUser(UserRole.ADMIN);

        String uploaderToken = jwtService.issueAccessToken(uploader);
        String reviewerToken = jwtService.issueAccessToken(reviewer);
        String adminToken = jwtService.issueAccessToken(admin);

        List<String> createdInvoiceIds = new java.util.ArrayList<>();
        try {
        Category travel = categoryRepository.findByNameIgnoreCase("Travel").orElseThrow();
        Category software = categoryRepository.findByNameIgnoreCase("Software and Subscriptions").orElseThrow();

        // Seeded wrong-total invoice -> must land in NEEDS_REVIEW with TOTAL_MISMATCH
        String inv1Number = "INV-WF-101-" + runTag;
        AgentExtractResult badTotalExtract = new AgentExtractResult(
            "Northwind Cloud Inc.",
            inv1Number,
            "2026-04-05",
            "2026-05-05",
            "USD",
            new BigDecimal("100.00"),
            new BigDecimal("10.00"),
            new BigDecimal("160.00"),
            List.of(new AgentExtractResult.AgentLineItem(
                1, "Cloud Hosting", new BigDecimal("1.0"), new BigDecimal("100.00"), new BigDecimal("100.00")
            )),
            Map.of("total_amount", new BigDecimal("0.98")),
            new BigDecimal("0.980"),
            "pdf_text",
            "gemini-3.5-flash-lite"
        );
        when(agentClient.extract(any(), anyString(), anyString())).thenReturn(badTotalExtract);
        when(agentClient.categorize(any())).thenReturn(new AgentCategorizeResult(
            List.of(new AgentCategorizeResult.CategorizedItem(1, "Travel", new BigDecimal("0.75"))),
            "gemini-3.5-flash-lite"
        ));
        when(agentClient.validate(any())).thenReturn(new AgentValidateResult(
            List.of(new AgentValidateResult.Finding(
                "LLM_CONSISTENCY", ValidationSeverity.INFO, true, "Header and footer vendor match.")),
            "gemini-3.5-flash-lite"
        ));

        MockMultipartFile pdf = new MockMultipartFile("files", "bad-total.pdf", "application/pdf", ("%PDF-1.7\nwf1-" + runTag).getBytes());
        MvcResult upload1 = mockMvc.perform(multipart("/api/v1/invoices")
                .file(pdf)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + uploaderToken))
            .andExpect(status().isMultiStatus())
            .andReturn();
        String inv1Id = objectMapper.readTree(upload1.getResponse().getContentAsString()).get(0).get("invoiceId").asText();
        createdInvoiceIds.add(inv1Id);
        assertThat(awaitFinish(inv1Id)).isEqualTo(InvoiceStatus.NEEDS_REVIEW);

        // USER cannot edit or approve (RBAC-02)
        mockMvc.perform(post("/api/v1/invoices/" + inv1Id + "/approve")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + uploaderToken))
            .andExpect(status().isForbidden());

        // REV-03: REVIEWER cannot approve while BLOCKING failure remains -> 422
        mockMvc.perform(post("/api/v1/invoices/" + inv1Id + "/approve")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + reviewerToken))
            .andExpect(status().isUnprocessableEntity())
            .andExpect(jsonPath("$.code").value("BLOCKING_VALIDATION_FAILED"));

        // Fetch current version
        JsonNode detail1 = objectMapper.readTree(
            mockMvc.perform(get("/api/v1/invoices/" + inv1Id)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + reviewerToken))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString()
        );
        int currentVersion = detail1.get("version").asInt();

        // REV-02: Fix totalAmount and line category
        String patchBody = objectMapper.writeValueAsString(Map.of(
            "version", currentVersion,
            "vendorName", "Northwind Cloud Inc.",
            "invoiceNumber", inv1Number,
            "invoiceDate", "2026-04-05",
            "dueDate", "2026-05-05",
            "currency", "USD",
            "subtotal", 100.00,
            "taxAmount", 10.00,
            "totalAmount", 110.00,
            "lineItems", List.of(Map.of(
                "lineNo", 1,
                "description", "Cloud Hosting",
                "quantity", 1.0,
                "unitPrice", 100.00,
                "lineTotal", 100.00,
                "categoryId", software.getId()
            ))
        ));
        JsonNode patched1 = objectMapper.readTree(
            mockMvc.perform(patch("/api/v1/invoices/" + inv1Id + "/data")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + reviewerToken)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(patchBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalAmount").value(110.0))
                .andExpect(jsonPath("$.categoryName").value(software.getName()))
                .andExpect(jsonPath("$.version").value(currentVersion + 1))
                .andReturn().getResponse().getContentAsString()
        );

        // Consecutive edit using returned version must succeed without requiring a page reload
        int nextVersion = patched1.get("version").asInt();
        String secondPatchBody = objectMapper.writeValueAsString(Map.of(
            "version", nextVersion,
            "vendorName", "Northwind Cloud Systems Inc.",
            "invoiceNumber", inv1Number,
            "invoiceDate", "2026-04-05",
            "dueDate", "2026-05-05",
            "currency", "USD",
            "subtotal", 100.00,
            "taxAmount", 10.00,
            "totalAmount", 110.00,
            "lineItems", List.of(Map.of(
                "lineNo", 1,
                "description", "Cloud Hosting",
                "quantity", 1.0,
                "unitPrice", 100.00,
                "lineTotal", 100.00,
                "categoryId", software.getId()
            ))
        ));
        mockMvc.perform(patch("/api/v1/invoices/" + inv1Id + "/data")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + reviewerToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(secondPatchBody))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.vendorName").value("Northwind Cloud Systems Inc."))
            .andExpect(jsonPath("$.version").value(currentVersion + 2));

        List<Correction> savedCorrections = correctionRepository.findAllByInvoiceIdOrderByCreatedAtDesc(inv1Id);
        assertThat(savedCorrections).anyMatch(c -> "total_amount".equals(c.getFieldName()));
        assertThat(savedCorrections).anyMatch(c -> "line_1.category".equals(c.getFieldName())
            && travel.getName().equals(c.getOldValue()) && software.getName().equals(c.getNewValue()));

        // REV-07: Stale version returns 409 CONFLICT
        mockMvc.perform(patch("/api/v1/invoices/" + inv1Id + "/data")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + reviewerToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(patchBody))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("VERSION_CONFLICT"));

        // REV-04: Now approve succeeds -> APPROVED
        mockMvc.perform(post("/api/v1/invoices/" + inv1Id + "/approve")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + reviewerToken))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("APPROVED"));

        // REV-08: Editing an APPROVED invoice is blocked -> 409
        int approvedVersion = invoiceRepository.findById(inv1Id).orElseThrow().getVersion();
        mockMvc.perform(patch("/api/v1/invoices/" + inv1Id + "/data")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + reviewerToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of(
                    "version", approvedVersion,
                    "vendorName", "Tamper"
                ))))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("INVOICE_LOCKED"));

        // RBAC-04: REVIEWER uploads invoice and tries to approve own upload -> 403; ADMIN can approve
        MockMultipartFile reviewerPdf = new MockMultipartFile("files", "rev-own.pdf", "application/pdf", ("%PDF-1.7\nwf2-" + runTag).getBytes());
        MvcResult upload2 = mockMvc.perform(multipart("/api/v1/invoices")
                .file(reviewerPdf)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + reviewerToken))
            .andExpect(status().isMultiStatus())
            .andReturn();
        String inv2Id = objectMapper.readTree(upload2.getResponse().getContentAsString()).get(0).get("invoiceId").asText();
        createdInvoiceIds.add(inv2Id);
        assertThat(awaitFinish(inv2Id)).isEqualTo(InvoiceStatus.NEEDS_REVIEW);

        mockMvc.perform(post("/api/v1/invoices/" + inv2Id + "/approve")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + reviewerToken))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.code").value("SELF_APPROVAL_FORBIDDEN"));

        // REV-05 & REV-06: Reject requires >= 5-char reason, then sets REJECTED
        mockMvc.perform(post("/api/v1/invoices/" + inv2Id + "/reject")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + reviewerToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("reason", "no"))))
            .andExpect(status().isBadRequest());

        mockMvc.perform(post("/api/v1/invoices/" + inv2Id + "/reject")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + reviewerToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("reason", "Duplicate vendor billing"))))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("REJECTED"))
            .andExpect(jsonPath("$.statusReason").value("Duplicate vendor billing"));

        // REV-09: Reprocess a NEEDS_REVIEW invoice -> 202 and runs pipeline again -> AUTO_APPROVED
        AgentExtractResult cleanExtract = new AgentExtractResult(
            "Brightleaf Office Supplies",
            "INV-WF-303-" + runTag,
            "2026-04-10",
            "2026-05-10",
            "USD",
            new BigDecimal("50.00"),
            new BigDecimal("5.00"),
            new BigDecimal("55.00"),
            List.of(new AgentExtractResult.AgentLineItem(
                1, "Copy Paper", new BigDecimal("1.0"), new BigDecimal("50.00"), new BigDecimal("50.00")
            )),
            Map.of("total_amount", new BigDecimal("0.97")),
            new BigDecimal("0.970"),
            "pdf_text",
            "gemini-3.5-flash-lite"
        );
        MockMultipartFile adminPdf = new MockMultipartFile("files", "reproc.pdf", "application/pdf", ("%PDF-1.7\nwf3-" + runTag).getBytes());
        MvcResult upload3 = mockMvc.perform(multipart("/api/v1/invoices")
                .file(adminPdf)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
            .andExpect(status().isMultiStatus())
            .andReturn();
        String inv3Id = objectMapper.readTree(upload3.getResponse().getContentAsString()).get(0).get("invoiceId").asText();
        createdInvoiceIds.add(inv3Id);
        assertThat(awaitFinish(inv3Id)).isEqualTo(InvoiceStatus.NEEDS_REVIEW);

        when(agentClient.extract(any(), anyString(), anyString())).thenReturn(cleanExtract);
        mockMvc.perform(post("/api/v1/invoices/" + inv3Id + "/reprocess")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + reviewerToken))
            .andExpect(status().isAccepted());
        assertThat(awaitFinish(inv3Id)).isEqualTo(InvoiceStatus.AUTO_APPROVED);
        } finally {
            for (String id : createdInvoiceIds) {
                mockMvc.perform(delete("/api/v1/invoices/" + id)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                    .andExpect(status().isNoContent());
            }
            userRepository.deleteAll(List.of(uploader, reviewer, admin));
        }
    }
}
