package com.asifkarim.invoiceagent;

import com.asifkarim.invoiceagent.config.AppWorkflowProperties;
import com.asifkarim.invoiceagent.invoice.Invoice;
import com.asifkarim.invoiceagent.invoice.InvoiceData;
import com.asifkarim.invoiceagent.invoice.InvoiceDataRepository;
import com.asifkarim.invoiceagent.invoice.InvoiceRepository;
import com.asifkarim.invoiceagent.invoice.InvoiceStatus;
import com.asifkarim.invoiceagent.invoice.LineItem;
import com.asifkarim.invoiceagent.invoice.ValidationResult;
import com.asifkarim.invoiceagent.invoice.ValidationService;
import com.asifkarim.invoiceagent.invoice.ValidationSeverity;
import com.asifkarim.invoiceagent.invoice.VendorNormalizer;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.lang.reflect.Constructor;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ValidationAndWorkflowUnitTests {

    @Mock
    private InvoiceRepository invoiceRepository;
    @Mock
    private InvoiceDataRepository invoiceDataRepository;

    private ValidationService validationService;

    private static final Instant FIXED_NOW = Instant.parse("2026-12-02T12:00:00Z");

    @BeforeEach
    void setUp() throws Exception {
        Constructor<ValidationService> ctor = ValidationService.class.getDeclaredConstructor(
            InvoiceRepository.class, InvoiceDataRepository.class, Clock.class
        );
        ctor.setAccessible(true);
        validationService = ctor.newInstance(
            invoiceRepository, invoiceDataRepository, Clock.fixed(FIXED_NOW, ZoneOffset.UTC)
        );
        lenient().when(invoiceRepository.existsByFileSha256AndIdNot(anyString(), anyString())).thenReturn(false);
        lenient().when(invoiceDataRepository.existsByVendorNormalizedAndInvoiceNumberAndTotalAmountAndInvoiceIdNot(
            any(), any(), any(), anyString())).thenReturn(false);
        lenient().when(invoiceDataRepository.findAllByVendorNormalizedAndInvoiceIdNot(any(), anyString()))
            .thenReturn(List.of());
    }

    private Invoice baseInvoice(String id) {
        Invoice inv = new Invoice();
        inv.setId(id);
        inv.setFileSha256("a".repeat(64));
        return inv;
    }

    private InvoiceData cleanData(Invoice inv) {
        InvoiceData data = new InvoiceData();
        data.setInvoice(inv);
        data.setVendorName("Northwind Cloud Inc.");
        data.setVendorNormalized("northwind cloud");
        data.setInvoiceNumber("INV-1001");
        data.setInvoiceDate(LocalDate.of(2026, 11, 15));
        data.setCurrency("USD");
        data.setSubtotal(new BigDecimal("100.00"));
        data.setTaxAmount(new BigDecimal("10.00"));
        data.setTotalAmount(new BigDecimal("110.00"));
        return data;
    }

    private List<LineItem> cleanLineItems(Invoice inv) {
        LineItem item = new LineItem();
        item.setInvoice(inv);
        item.setLineNo(1);
        item.setDescription("Cloud Hosting");
        item.setLineTotal(new BigDecimal("100.00"));
        return List.of(item);
    }

    private ValidationResult findRule(List<ValidationResult> results, String code) {
        return results.stream().filter(r -> code.equals(r.getRuleCode())).findFirst().orElseThrow();
    }

    @Test
    void cleanInvoicePassesAllTenDeterministicRules() {
        Invoice inv = baseInvoice(UUID.randomUUID().toString());
        List<ValidationResult> results = validationService.evaluateDeterministicRules(
            inv, cleanData(inv), cleanLineItems(inv)
        );
        assertThat(results).hasSize(10);
        assertThat(results).allMatch(ValidationResult::isPassed);
    }

    @Test
    void eachDeterministicRuleDetectsItsFailureCondition() {
        Invoice inv = baseInvoice("inv-1");

        // 1. MISSING_REQUIRED_FIELD
        InvoiceData missing = cleanData(inv);
        missing.setInvoiceNumber(null);
        assertThat(findRule(validationService.evaluateDeterministicRules(inv, missing, cleanLineItems(inv)),
            "MISSING_REQUIRED_FIELD").isPassed()).isFalse();

        // 2. LINE_SUM_MISMATCH
        InvoiceData lineMismatch = cleanData(inv);
        lineMismatch.setSubtotal(new BigDecimal("120.00"));
        lineMismatch.setTotalAmount(new BigDecimal("130.00"));
        assertThat(findRule(validationService.evaluateDeterministicRules(inv, lineMismatch, cleanLineItems(inv)),
            "LINE_SUM_MISMATCH").isPassed()).isFalse();

        // 3. TOTAL_MISMATCH
        InvoiceData totalMismatch = cleanData(inv);
        totalMismatch.setTotalAmount(new BigDecimal("160.00"));
        assertThat(findRule(validationService.evaluateDeterministicRules(inv, totalMismatch, cleanLineItems(inv)),
            "TOTAL_MISMATCH").isPassed()).isFalse();

        // 4. DUPLICATE_INVOICE
        when(invoiceDataRepository.existsByVendorNormalizedAndInvoiceNumberAndTotalAmountAndInvoiceIdNot(
            "northwind cloud", "INV-1001", new BigDecimal("110.00"), "inv-1")).thenReturn(true);
        assertThat(findRule(validationService.evaluateDeterministicRules(inv, cleanData(inv), cleanLineItems(inv)),
            "DUPLICATE_INVOICE").isPassed()).isFalse();
        when(invoiceDataRepository.existsByVendorNormalizedAndInvoiceNumberAndTotalAmountAndInvoiceIdNot(
            any(), any(), any(), anyString())).thenReturn(false);

        // 5. DUPLICATE_FILE
        when(invoiceRepository.existsByFileSha256AndIdNot(inv.getFileSha256(), "inv-1")).thenReturn(true);
        assertThat(findRule(validationService.evaluateDeterministicRules(inv, cleanData(inv), cleanLineItems(inv)),
            "DUPLICATE_FILE").isPassed()).isFalse();
        when(invoiceRepository.existsByFileSha256AndIdNot(anyString(), anyString())).thenReturn(false);

        // 6. FUTURE_DATE
        InvoiceData future = cleanData(inv);
        future.setInvoiceDate(LocalDate.of(2028, 1, 1));
        assertThat(findRule(validationService.evaluateDeterministicRules(inv, future, cleanLineItems(inv)),
            "FUTURE_DATE").isPassed()).isFalse();

        // 7. STALE_DATE
        InvoiceData stale = cleanData(inv);
        stale.setInvoiceDate(LocalDate.of(2024, 1, 1));
        assertThat(findRule(validationService.evaluateDeterministicRules(inv, stale, cleanLineItems(inv)),
            "STALE_DATE").isPassed()).isFalse();

        // 8. NEGATIVE_AMOUNT
        InvoiceData negative = cleanData(inv);
        negative.setTotalAmount(new BigDecimal("-10.00"));
        assertThat(findRule(validationService.evaluateDeterministicRules(inv, negative, cleanLineItems(inv)),
            "NEGATIVE_AMOUNT").isPassed()).isFalse();

        // 9. UNUSUAL_AMOUNT (>= 5 priors, > 3 stdDev)
        List<InvoiceData> priors = new ArrayList<>();
        for (double amt : new double[]{98.0, 100.0, 101.0, 99.0, 102.0}) {
            InvoiceData p = new InvoiceData();
            p.setTotalAmount(BigDecimal.valueOf(amt));
            priors.add(p);
        }
        when(invoiceDataRepository.findAllByVendorNormalizedAndInvoiceIdNot("northwind cloud", "inv-1"))
            .thenReturn(priors);
        InvoiceData outlier = cleanData(inv);
        outlier.setSubtotal(new BigDecimal("500.00"));
        outlier.setTaxAmount(BigDecimal.ZERO);
        outlier.setTotalAmount(new BigDecimal("500.00"));
        assertThat(findRule(validationService.evaluateDeterministicRules(inv, outlier, List.of()),
            "UNUSUAL_AMOUNT").isPassed()).isFalse();

        // 10. TAX_RATE_IMPLAUSIBLE (> 30% of subtotal)
        InvoiceData highTax = cleanData(inv);
        highTax.setTaxAmount(new BigDecimal("35.00"));
        highTax.setTotalAmount(new BigDecimal("135.00"));
        assertThat(findRule(validationService.evaluateDeterministicRules(inv, highTax, cleanLineItems(inv)),
            "TAX_RATE_IMPLAUSIBLE").isPassed()).isFalse();
    }

    @Test
    void statusDecisionRespectsThresholdAutoApproveSwitchAndBlockingRules() {
        AppWorkflowProperties autoOn = new AppWorkflowProperties(true, new BigDecimal("0.90"));
        AppWorkflowProperties autoOff = new AppWorkflowProperties(false, new BigDecimal("0.90"));

        ValidationResult warningFail = new ValidationResult();
        warningFail.setRuleCode("STALE_DATE");
        warningFail.setSeverity(ValidationSeverity.WARNING);
        warningFail.setPassed(false);

        ValidationResult blockingFail = new ValidationResult();
        blockingFail.setRuleCode("TOTAL_MISMATCH");
        blockingFail.setSeverity(ValidationSeverity.BLOCKING);
        blockingFail.setPassed(false);

        // Clean + high confidence + auto-approve enabled -> AUTO_APPROVED (warnings alone do not block)
        assertThat(ValidationService.decidePostProcessingStatus(new BigDecimal("0.92"), List.of(warningFail), autoOn))
            .isEqualTo(InvoiceStatus.AUTO_APPROVED);

        // Auto-approve disabled -> NEEDS_REVIEW
        assertThat(ValidationService.decidePostProcessingStatus(new BigDecimal("0.95"), List.of(), autoOff))
            .isEqualTo(InvoiceStatus.NEEDS_REVIEW);

        // Confidence below threshold -> NEEDS_REVIEW
        assertThat(ValidationService.decidePostProcessingStatus(new BigDecimal("0.89"), List.of(), autoOn))
            .isEqualTo(InvoiceStatus.NEEDS_REVIEW);

        // Any BLOCKING failure -> NEEDS_REVIEW even with 0.99 confidence
        assertThat(ValidationService.decidePostProcessingStatus(new BigDecimal("0.99"), List.of(blockingFail), autoOn))
            .isEqualTo(InvoiceStatus.NEEDS_REVIEW);
    }

    @Test
    void allSeededErrorsInExpectedJsonAreDetectedWithZeroAutoApprovals() throws Exception {
        Path expectedPath = Path.of("../agents/tests/fixtures/invoices/expected.json").normalize();
        assertThat(Files.exists(expectedPath)).isTrue();

        ObjectMapper mapper = new ObjectMapper();
        JsonNode records = mapper.readTree(Files.readString(expectedPath));
        assertThat(records.size()).isEqualTo(50);

        AppWorkflowProperties autoOn = new AppWorkflowProperties(true, new BigDecimal("0.90"));
        Set<String> seenKeys = new HashSet<>();
        int seededErrorCount = 0;
        int wrongAutoApprovals = 0;

        for (JsonNode rec : records) {
            String filename = rec.get("filename").asText();
            String seededError = rec.get("seeded_error").isNull() ? null : rec.get("seeded_error").asText();
            Invoice inv = baseInvoice(filename);
            InvoiceData data = new InvoiceData();
            data.setInvoice(inv);
            data.setVendorName(rec.get("vendor_name").asText(null));
            data.setVendorNormalized(VendorNormalizer.normalize(data.getVendorName()));
            data.setInvoiceNumber(rec.get("invoice_number").isNull() ? null : rec.get("invoice_number").asText());
            data.setInvoiceDate(rec.get("invoice_date").isNull() ? null : LocalDate.parse(rec.get("invoice_date").asText()));
            data.setSubtotal(rec.get("subtotal").decimalValue());
            data.setTaxAmount(rec.get("tax_amount").decimalValue());
            data.setTotalAmount(rec.get("total_amount").decimalValue());

            List<LineItem> items = new ArrayList<>();
            for (JsonNode li : rec.get("line_items")) {
                LineItem item = new LineItem();
                item.setInvoice(inv);
                item.setLineNo(li.get("line_no").asInt());
                item.setDescription(li.get("description").asText());
                item.setLineTotal(li.get("line_total").decimalValue());
                items.add(item);
            }

            String dupKey = data.getVendorNormalized() + "|" + data.getInvoiceNumber() + "|" + data.getTotalAmount();
            boolean isDup = !seenKeys.add(dupKey);
            when(invoiceDataRepository.existsByVendorNormalizedAndInvoiceNumberAndTotalAmountAndInvoiceIdNot(
                any(), any(), any(), anyString())).thenReturn(isDup);

            List<ValidationResult> results = validationService.evaluateDeterministicRules(inv, data, items);
            InvoiceStatus status = ValidationService.decidePostProcessingStatus(new BigDecimal("0.99"), results, autoOn);

            if (seededError != null) {
                seededErrorCount++;
                assertThat(ValidationService.hasBlockingFailure(results))
                    .as("Expected blocking failure for %s (%s)", filename, seededError)
                    .isTrue();
                if (status == InvoiceStatus.AUTO_APPROVED) {
                    wrongAutoApprovals++;
                }
            }
        }

        assertThat(seededErrorCount).isEqualTo(10);
        assertThat(wrongAutoApprovals).isZero();
    }
}
