package com.asifkarim.invoiceagent;

import com.asifkarim.invoiceagent.agent.AgentName;
import com.asifkarim.invoiceagent.agent.AgentRun;
import com.asifkarim.invoiceagent.agent.AgentRunRepository;
import com.asifkarim.invoiceagent.agent.AgentRunStatus;
import com.asifkarim.invoiceagent.audit.AuditActorType;
import com.asifkarim.invoiceagent.audit.AuditLog;
import com.asifkarim.invoiceagent.audit.AuditLogRepository;
import com.asifkarim.invoiceagent.auth.RefreshToken;
import com.asifkarim.invoiceagent.auth.RefreshTokenRepository;
import com.asifkarim.invoiceagent.category.Category;
import com.asifkarim.invoiceagent.category.CategoryRepository;
import com.asifkarim.invoiceagent.invoice.Correction;
import com.asifkarim.invoiceagent.invoice.CorrectionRepository;
import com.asifkarim.invoiceagent.invoice.Invoice;
import com.asifkarim.invoiceagent.invoice.InvoiceData;
import com.asifkarim.invoiceagent.invoice.InvoiceDataRepository;
import com.asifkarim.invoiceagent.invoice.InvoiceRepository;
import com.asifkarim.invoiceagent.invoice.InvoiceStatus;
import com.asifkarim.invoiceagent.invoice.LineItem;
import com.asifkarim.invoiceagent.invoice.LineItemRepository;
import com.asifkarim.invoiceagent.invoice.ValidationResult;
import com.asifkarim.invoiceagent.invoice.ValidationResultRepository;
import com.asifkarim.invoiceagent.invoice.ValidationSeverity;
import com.asifkarim.invoiceagent.report.MonthlyReport;
import com.asifkarim.invoiceagent.report.MonthlyReportRepository;
import com.asifkarim.invoiceagent.user.User;
import com.asifkarim.invoiceagent.user.UserRepository;
import com.asifkarim.invoiceagent.user.UserRole;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@EnabledIfEnvironmentVariable(named = "MYSQL_TEST_ENABLED", matches = "true")
class DatabaseMigrationAndRepositoryTests {

    @Autowired
    private UserRepository userRepository;
    @Autowired
    private RefreshTokenRepository refreshTokenRepository;
    @Autowired
    private CategoryRepository categoryRepository;
    @Autowired
    private InvoiceRepository invoiceRepository;
    @Autowired
    private InvoiceDataRepository invoiceDataRepository;
    @Autowired
    private LineItemRepository lineItemRepository;
    @Autowired
    private ValidationResultRepository validationResultRepository;
    @Autowired
    private AgentRunRepository agentRunRepository;
    @Autowired
    private CorrectionRepository correctionRepository;
    @Autowired
    private MonthlyReportRepository monthlyReportRepository;
    @Autowired
    private AuditLogRepository auditLogRepository;
    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void seededCategoriesArePresent() {
        List<Category> active = categoryRepository.findAllByIsActiveTrueOrderByNameAsc();
        assertThat(active).hasSizeGreaterThanOrEqualTo(10);
        assertThat(categoryRepository.findByNameIgnoreCase("Travel")).isPresent();
        assertThat(categoryRepository.findByNameIgnoreCase("Software and Subscriptions")).isPresent();
    }

    @Test
    void repositoriesPersistAndEnforceOptimisticLocking() {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        User uploader = new User();
        uploader.setEmail("uploader-" + suffix + "@example.com");
        uploader.setPasswordHash("$2a$12$dummyhashvalueforrepositorytest1234567890123456789012");
        uploader.setFullName("Test Uploader");
        uploader.setRole(UserRole.USER);
        uploader = userRepository.saveAndFlush(uploader);

        String tokenHash = (suffix + "a".repeat(64)).substring(0, 64);
        RefreshToken refreshToken = new RefreshToken();
        refreshToken.setUser(uploader);
        refreshToken.setTokenHash(tokenHash);
        refreshToken.setExpiresAt(Instant.now().plus(7, ChronoUnit.DAYS));
        refreshTokenRepository.saveAndFlush(refreshToken);
        assertThat(refreshTokenRepository.findByTokenHash(tokenHash)).isPresent();

        Category travel = categoryRepository.findByNameIgnoreCase("Travel").orElseThrow();

        Invoice invoice = new Invoice();
        invoice.setUploadedBy(uploader);
        invoice.setOriginalFilename("sample.pdf");
        invoice.setStoredFilename(UUID.randomUUID() + ".pdf");
        invoice.setMimeType("application/pdf");
        invoice.setFileSizeBytes(1024L);
        invoice.setFileSha256("b".repeat(64));
        invoice.setStatus(InvoiceStatus.NEEDS_REVIEW);
        invoice.setOverallConfidence(new BigDecimal("0.945"));
        invoice = invoiceRepository.saveAndFlush(invoice);

        InvoiceData data = new InvoiceData();
        data.setInvoice(invoice);
        data.setVendorName("Summit Travel Group");
        data.setVendorNormalized("summit travel group");
        data.setInvoiceNumber("INV-" + suffix);
        data.setInvoiceDate(LocalDate.of(2026, 3, 15));
        data.setCurrency("USD");
        data.setSubtotal(new BigDecimal("100.00"));
        data.setTaxAmount(new BigDecimal("10.00"));
        data.setTotalAmount(new BigDecimal("110.00"));
        data.setCategory(travel);
        data.setExtractionConfidence(new BigDecimal("0.950"));
        data.setFieldConfidence(Map.of("vendor_name", new BigDecimal("0.980")));
        invoiceDataRepository.saveAndFlush(data);

        LineItem lineItem = new LineItem();
        lineItem.setInvoice(invoice);
        lineItem.setLineNo(1);
        lineItem.setDescription("Flight ticket");
        lineItem.setQuantity(new BigDecimal("1.000"));
        lineItem.setUnitPrice(new BigDecimal("100.00"));
        lineItem.setLineTotal(new BigDecimal("100.00"));
        lineItem.setCategory(travel);
        lineItem.setCategoryConfidence(new BigDecimal("0.960"));
        lineItemRepository.saveAndFlush(lineItem);

        ValidationResult validation = new ValidationResult();
        validation.setInvoice(invoice);
        validation.setRuleCode("TOTAL_MISMATCH");
        validation.setSeverity(ValidationSeverity.BLOCKING);
        validation.setPassed(true);
        validation.setMessage("Totals match");
        validationResultRepository.saveAndFlush(validation);

        AgentRun agentRun = new AgentRun();
        agentRun.setInvoice(invoice);
        agentRun.setAgentName(AgentName.EXTRACTION);
        agentRun.setStatus(AgentRunStatus.SUCCESS);
        agentRun.setDurationMs(1250);
        agentRun.setModel("gemini-3.5-flash-lite");
        agentRunRepository.saveAndFlush(agentRun);

        Correction correction = new Correction();
        correction.setInvoice(invoice);
        correction.setFieldName("vendor_name");
        correction.setOldValue("Summit Travel");
        correction.setNewValue("Summit Travel Group");
        correction.setCorrectedBy(uploader);
        correctionRepository.saveAndFlush(correction);

        String reportPeriod = "2099-" + String.format("%02d", (Math.abs(suffix.hashCode()) % 12) + 1);
        monthlyReportRepository.findByPeriod(reportPeriod).ifPresent(monthlyReportRepository::delete);
        MonthlyReport report = new MonthlyReport();
        report.setPeriod(reportPeriod);
        report.setSummaryJson(Map.of("totalSpend", 110.00));
        report.setNarrative("Summary text");
        report.setGeneratedBy(uploader);
        monthlyReportRepository.saveAndFlush(report);

        // Optimistic locking check
        Invoice staleCopy = invoiceRepository.findById(invoice.getId()).orElseThrow();
        Invoice freshCopy = invoiceRepository.findById(invoice.getId()).orElseThrow();
        freshCopy.setStatus(InvoiceStatus.APPROVED);
        invoiceRepository.saveAndFlush(freshCopy);

        staleCopy.setStatus(InvoiceStatus.REJECTED);
        assertThatThrownBy(() -> invoiceRepository.saveAndFlush(staleCopy))
            .isInstanceOf(OptimisticLockingFailureException.class);

        // Clean up test rows in FK order
        monthlyReportRepository.delete(report);
        correctionRepository.delete(correction);
        agentRunRepository.delete(agentRun);
        invoiceRepository.deleteById(invoice.getId());
        refreshTokenRepository.delete(refreshToken);
        userRepository.delete(uploader);
    }

    @Test
    void appDatabaseUserCannotUpdateOrDeleteAuditLog() {
        AuditLog entry = new AuditLog();
        entry.setActorType(AuditActorType.SYSTEM);
        entry.setAction("PHASE2_PRIVILEGE_CHECK");
        entry.setEntityType("audit_log");
        entry.setDetails(Map.of("check", "append_only"));
        AuditLog saved = auditLogRepository.save(entry);
        assertThat(saved.getId()).isNotNull();

        assertThatThrownBy(() ->
            jdbcTemplate.update("UPDATE audit_log SET action = 'TAMPERED' WHERE id = ?", saved.getId())
        ).isInstanceOf(DataAccessException.class);

        assertThatThrownBy(() ->
            jdbcTemplate.update("DELETE FROM audit_log WHERE id = ?", saved.getId())
        ).isInstanceOf(DataAccessException.class);
    }
}
