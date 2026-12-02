package com.asifkarim.invoiceagent;

import com.asifkarim.invoiceagent.agent.AgentClient;
import com.asifkarim.invoiceagent.agent.AgentClientException;
import com.asifkarim.invoiceagent.agent.AgentReportResult;
import com.asifkarim.invoiceagent.auth.JwtService;
import com.asifkarim.invoiceagent.category.Category;
import com.asifkarim.invoiceagent.category.CategoryRepository;
import com.asifkarim.invoiceagent.invoice.Invoice;
import com.asifkarim.invoiceagent.invoice.InvoiceData;
import com.asifkarim.invoiceagent.invoice.InvoiceDataRepository;
import com.asifkarim.invoiceagent.invoice.InvoiceRepository;
import com.asifkarim.invoiceagent.invoice.InvoiceStatus;
import com.asifkarim.invoiceagent.report.MonthlyReportRepository;
import com.asifkarim.invoiceagent.user.User;
import com.asifkarim.invoiceagent.user.UserRepository;
import com.asifkarim.invoiceagent.user.UserRole;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(
    properties = {
        "app.security.jwt-secret=phase7-dashboard-report-jwt-secret-32-bytes"
    }
)
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "MYSQL_TEST_ENABLED", matches = "true")
class DashboardReportAndAdminIntegrationTests {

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
    private InvoiceDataRepository invoiceDataRepository;
    @Autowired
    private MonthlyReportRepository monthlyReportRepository;
    @Autowired
    private PasswordEncoder passwordEncoder;
    @Autowired
    private JwtService jwtService;

    @MockitoBean
    private AgentClient agentClient;

    private User createUser(UserRole role) {
        User u = new User();
        u.setEmail(role.name().toLowerCase() + "-p7-" + UUID.randomUUID().toString().substring(0, 8) + "@example.com");
        u.setFullName("P7 " + role.name());
        u.setPasswordHash(passwordEncoder.encode("Phase7Pass#2026"));
        u.setRole(role);
        u.setActive(true);
        return userRepository.saveAndFlush(u);
    }

    private Invoice createInvoiceWithData(
        User owner,
        InvoiceStatus status,
        String vendor,
        LocalDate invoiceDate,
        BigDecimal totalAmount,
        Category category
    ) {
        String tag = UUID.randomUUID().toString();
        Invoice inv = new Invoice();
        inv.setId(tag);
        inv.setUploadedBy(owner);
        inv.setOriginalFilename(tag + ".pdf");
        inv.setStoredFilename(tag + ".pdf");
        inv.setMimeType("application/pdf");
        inv.setFileSizeBytes(1024L);
        inv.setFileSha256(tag.replace("-", "") + "00000000000000000000000000000000");
        inv.setStatus(status);
        inv.setOverallConfidence(new BigDecimal("0.950"));
        inv = invoiceRepository.saveAndFlush(inv);

        InvoiceData data = new InvoiceData();
        data.setInvoice(inv);
        data.setVendorName(vendor);
        data.setVendorNormalized(vendor.toLowerCase());
        data.setInvoiceNumber("INV-" + tag.substring(0, 6));
        data.setInvoiceDate(invoiceDate);
        data.setCurrency("USD");
        data.setSubtotal(totalAmount);
        data.setTaxAmount(BigDecimal.ZERO);
        data.setTotalAmount(totalAmount);
        data.setCategory(category);
        invoiceDataRepository.saveAndFlush(data);
        return inv;
    }

    @Test
    void dashboardSummaryMonthlyReportCsvExportAndAdminEndpointsWorkEndToEnd() throws Exception {
        String month = "2025-11";
        LocalDate novDate = LocalDate.of(2025, 11, 12);
        LocalDate octDate = LocalDate.of(2025, 10, 10);

        User userA = createUser(UserRole.USER);
        User userB = createUser(UserRole.USER);
        User reviewer = createUser(UserRole.REVIEWER);
        User admin = createUser(UserRole.ADMIN);

        String userAToken = jwtService.issueAccessToken(userA);
        String reviewerToken = jwtService.issueAccessToken(reviewer);
        String adminToken = jwtService.issueAccessToken(admin);

        Category software = categoryRepository.findByNameIgnoreCase("Software and Subscriptions").orElseThrow();
        Category travel = categoryRepository.findByNameIgnoreCase("Travel").orElseThrow();

        List<String> createdInvoiceIds = new ArrayList<>();
        String createdCategoryId = null;

        try {
            // 2025-11 data:
            // userA: AUTO_APPROVED 200.00 (Software)
            // userB: APPROVED 300.50 (Travel), formula-like vendor "=SUM(A1)"
            // userB: NEEDS_REVIEW 50.00 (Software) -> NOT counted in spend, IS counted in processed & awaitingReview
            // userB: APPROVED 100.00 in 2025-10 -> previous month spend
            Invoice inv1 = createInvoiceWithData(userA, InvoiceStatus.AUTO_APPROVED, "Northwind Cloud", novDate, new BigDecimal("200.00"), software);
            Invoice inv2 = createInvoiceWithData(userB, InvoiceStatus.APPROVED, "=SUM(A1)", novDate.plusDays(1), new BigDecimal("300.50"), travel);
            Invoice inv3 = createInvoiceWithData(userB, InvoiceStatus.NEEDS_REVIEW, "Delta Air", novDate.plusDays(2), new BigDecimal("50.00"), software);
            Invoice inv4 = createInvoiceWithData(userB, InvoiceStatus.APPROVED, "Previous Vendor", octDate, new BigDecimal("100.00"), software);
            createdInvoiceIds.addAll(List.of(inv1.getId(), inv2.getId(), inv3.getId(), inv4.getId()));

            // Dashboard as USER sees own spend only (200.00)
            mockMvc.perform(get("/api/v1/dashboard/summary")
                    .param("month", month)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + userAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalSpend").value(200.00))
                .andExpect(jsonPath("$.invoicesProcessed").value(1))
                .andExpect(jsonPath("$.autoApprovedRate").value(1.0));

            // Dashboard as REVIEWER sees exact aggregate across all visible invoices in 2025-11 (200 + 300.50 = 500.50)
            MvcResult dashRes = mockMvc.perform(get("/api/v1/dashboard/summary")
                    .param("month", month)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + reviewerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.month").value(month))
                .andExpect(jsonPath("$.totalSpend").value(500.50))
                .andExpect(jsonPath("$.invoicesProcessed").value(3))
                .andExpect(jsonPath("$.spendByMonth.length()").value(6))
                .andReturn();

            JsonNode dashJson = objectMapper.readTree(dashRes.getResponse().getContentAsString());
            double catSum = 0.0;
            for (JsonNode item : dashJson.get("spendByCategory")) {
                catSum += item.get("amount").asDouble();
            }
            assertThat(catSum).isEqualTo(500.50);

            // Monthly report 404 before generation, USER forbidden
            mockMvc.perform(get("/api/v1/reports/monthly/" + month)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + userAToken))
                .andExpect(status().isForbidden());

            mockMvc.perform(get("/api/v1/reports/monthly/" + month)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + reviewerToken))
                .andExpect(status().isNotFound());

            // Generate report with mocked AgentClient -> saves summary + narrative
            when(agentClient.generateReport(any())).thenReturn(new AgentReportResult(
                "November approved spend totaled USD 500.50 across 2 approved invoices.",
                "gemini-3.5-flash-lite"
            ));
            mockMvc.perform(post("/api/v1/reports/monthly/" + month)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + reviewerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.period").value(month))
                .andExpect(jsonPath("$.summary.totalSpend").value(500.50))
                .andExpect(jsonPath("$.narrative").value("November approved spend totaled USD 500.50 across 2 approved invoices."));

            // Regenerate report when agent fails -> still returns 200 with figures & null narrative
            when(agentClient.generateReport(any()))
                .thenThrow(new AgentClientException("AGENT_UNAVAILABLE", "Down", false));
            mockMvc.perform(post("/api/v1/reports/monthly/" + month)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + reviewerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.summary.totalSpend").value(500.50))
                .andExpect(jsonPath("$.narrative").isEmpty());

            // CSV export: RBAC for USER, formula-injection neutralized for REVIEWER
            mockMvc.perform(get("/api/v1/reports/export")
                    .param("from", "2025-11-01")
                    .param("to", "2025-11-30")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + userAToken))
                .andExpect(status().isForbidden());

            MvcResult csvRes = mockMvc.perform(get("/api/v1/reports/export")
                    .param("from", "2025-11-01")
                    .param("to", "2025-11-30")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + reviewerToken))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, "text/csv;charset=utf-8"))
                .andReturn();

            String csvText = csvRes.getResponse().getContentAsString();
            assertThat(csvText).contains("Northwind Cloud");
            assertThat(csvText).contains("\"'=SUM(A1)\"");
            assertThat(csvText).doesNotContain("Delta Air");

            // Admin Categories CRUD
            mockMvc.perform(post("/api/v1/categories")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + reviewerToken)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(objectMapper.writeValueAsString(Map.of("name", "Temp Category"))))
                .andExpect(status().isForbidden());

            String uniqueCatName = "Logistics " + UUID.randomUUID().toString().substring(0, 6);
            MvcResult catCreate = mockMvc.perform(post("/api/v1/categories")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(objectMapper.writeValueAsString(Map.of(
                        "name", uniqueCatName,
                        "description", "Shipping and freight"
                    ))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.name").value(uniqueCatName))
                .andReturn();
            createdCategoryId = objectMapper.readTree(catCreate.getResponse().getContentAsString()).get("id").asText();

            mockMvc.perform(post("/api/v1/categories")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(objectMapper.writeValueAsString(Map.of("name", uniqueCatName))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CATEGORY_EXISTS"));

            mockMvc.perform(patch("/api/v1/categories/" + createdCategoryId)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(objectMapper.writeValueAsString(Map.of("isActive", false))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.isActive").value(false));

            // Admin Audit log query & RBAC
            mockMvc.perform(get("/api/v1/admin/audit-log")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + reviewerToken))
                .andExpect(status().isForbidden());

            mockMvc.perform(get("/api/v1/admin/audit-log")
                    .param("actorType", "USER")
                    .param("action", "CATEGORY_CREATED")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].action").value("CATEGORY_CREATED"));
        } finally {
            monthlyReportRepository.findByPeriod(month).ifPresent(monthlyReportRepository::delete);
            for (String invId : createdInvoiceIds) {
                invoiceRepository.findById(invId).ifPresent(invoiceRepository::delete);
            }
            if (createdCategoryId != null) {
                categoryRepository.findById(createdCategoryId).ifPresent(categoryRepository::delete);
            }
            userRepository.deleteAll(List.of(userA, userB, reviewer, admin));
        }
    }
}
