package com.asifkarim.invoiceagent.invoice;

import com.asifkarim.invoiceagent.agent.AgentValidateRequest;
import com.asifkarim.invoiceagent.agent.AgentValidateResult;
import com.asifkarim.invoiceagent.config.AppWorkflowProperties;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

@Service
public class ValidationService {

    private static final BigDecimal AMOUNT_TOLERANCE = new BigDecimal("0.01");
    private static final BigDecimal MAX_TAX_RATIO = new BigDecimal("0.30");
    private static final int MIN_HISTORY_FOR_OUTLIER = 5;

    private final InvoiceRepository invoiceRepository;
    private final InvoiceDataRepository invoiceDataRepository;
    private final Clock clock;

    @Autowired
    public ValidationService(
        InvoiceRepository invoiceRepository,
        InvoiceDataRepository invoiceDataRepository
    ) {
        this(invoiceRepository, invoiceDataRepository, Clock.systemUTC());
    }

    ValidationService(
        InvoiceRepository invoiceRepository,
        InvoiceDataRepository invoiceDataRepository,
        Clock clock
    ) {
        this.invoiceRepository = invoiceRepository;
        this.invoiceDataRepository = invoiceDataRepository;
        this.clock = clock;
    }

    public List<ValidationResult> evaluateDeterministicRules(
        Invoice invoice,
        InvoiceData data,
        List<LineItem> lineItems
    ) {
        List<ValidationResult> results = new ArrayList<>();
        LocalDate todayUtc = LocalDate.now(clock.withZone(ZoneOffset.UTC));

        // 1. MISSING_REQUIRED_FIELD (BLOCKING)
        List<String> missing = new ArrayList<>();
        if (data.getVendorName() == null || data.getVendorName().isBlank()) {
            missing.add("vendor name");
        }
        if (data.getInvoiceNumber() == null || data.getInvoiceNumber().isBlank()) {
            missing.add("invoice number");
        }
        if (data.getInvoiceDate() == null) {
            missing.add("invoice date");
        }
        if (data.getTotalAmount() == null) {
            missing.add("total amount");
        }
        results.add(buildResult(
            invoice,
            "MISSING_REQUIRED_FIELD",
            ValidationSeverity.BLOCKING,
            missing.isEmpty(),
            missing.isEmpty()
                ? "All required fields are present."
                : "Missing required fields: " + String.join(", ", missing) + "."
        ));

        // 2. LINE_SUM_MISMATCH (BLOCKING)
        boolean lineSumPassed = true;
        String lineSumMsg = "Line item totals match subtotal.";
        if (lineItems != null && !lineItems.isEmpty() && data.getSubtotal() != null) {
            BigDecimal sum = lineItems.stream()
                .map(LineItem::getLineTotal)
                .filter(Objects::nonNull)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
            if (sum.subtract(data.getSubtotal()).abs().compareTo(AMOUNT_TOLERANCE) > 0) {
                lineSumPassed = false;
                lineSumMsg = "Sum of line items (" + sum + ") differs from subtotal (" + data.getSubtotal() + ").";
            }
        }
        results.add(buildResult(invoice, "LINE_SUM_MISMATCH", ValidationSeverity.BLOCKING, lineSumPassed, lineSumMsg));

        // 3. TOTAL_MISMATCH (BLOCKING)
        boolean totalMatchPassed = true;
        String totalMatchMsg = "Subtotal plus tax matches total.";
        if (data.getSubtotal() != null && data.getTotalAmount() != null) {
            BigDecimal tax = data.getTaxAmount() != null ? data.getTaxAmount() : BigDecimal.ZERO;
            BigDecimal expectedTotal = data.getSubtotal().add(tax);
            if (expectedTotal.subtract(data.getTotalAmount()).abs().compareTo(AMOUNT_TOLERANCE) > 0) {
                totalMatchPassed = false;
                totalMatchMsg = "Subtotal plus tax (" + expectedTotal + ") differs from total (" + data.getTotalAmount() + ").";
            }
        }
        results.add(buildResult(invoice, "TOTAL_MISMATCH", ValidationSeverity.BLOCKING, totalMatchPassed, totalMatchMsg));

        // 4. DUPLICATE_INVOICE (BLOCKING)
        boolean duplicateInvoice = false;
        if (data.getVendorNormalized() != null
            && data.getInvoiceNumber() != null && !data.getInvoiceNumber().isBlank()
            && data.getTotalAmount() != null) {
            duplicateInvoice = invoiceDataRepository
                .existsByVendorNormalizedAndInvoiceNumberAndTotalAmountAndInvoiceIdNot(
                    data.getVendorNormalized(),
                    data.getInvoiceNumber(),
                    data.getTotalAmount(),
                    invoice.getId()
                );
        }
        results.add(buildResult(
            invoice,
            "DUPLICATE_INVOICE",
            ValidationSeverity.BLOCKING,
            !duplicateInvoice,
            duplicateInvoice
                ? "An invoice with the same vendor, invoice number, and total already exists."
                : "No duplicate invoice record found."
        ));

        // 5. DUPLICATE_FILE (BLOCKING)
        boolean duplicateFile = invoiceRepository.existsByFileSha256AndIdNot(invoice.getFileSha256(), invoice.getId());
        results.add(buildResult(
            invoice,
            "DUPLICATE_FILE",
            ValidationSeverity.BLOCKING,
            !duplicateFile,
            duplicateFile
                ? "This exact file has already been uploaded."
                : "File hash is unique."
        ));

        // 6. FUTURE_DATE (BLOCKING)
        boolean futureDate = data.getInvoiceDate() != null && data.getInvoiceDate().isAfter(todayUtc);
        results.add(buildResult(
            invoice,
            "FUTURE_DATE",
            ValidationSeverity.BLOCKING,
            !futureDate,
            futureDate ? "Invoice date is in the future." : "Invoice date is not in the future."
        ));

        // 7. STALE_DATE (WARNING)
        boolean staleDate = data.getInvoiceDate() != null && data.getInvoiceDate().isBefore(todayUtc.minusYears(2));
        results.add(buildResult(
            invoice,
            "STALE_DATE",
            ValidationSeverity.WARNING,
            !staleDate,
            staleDate ? "Invoice date is older than 2 years." : "Invoice date is within 2 years."
        ));

        // 8. NEGATIVE_AMOUNT (WARNING)
        boolean hasNegative = isNegative(data.getSubtotal())
            || isNegative(data.getTaxAmount())
            || isNegative(data.getTotalAmount())
            || (lineItems != null && lineItems.stream().anyMatch(item -> isNegative(item.getLineTotal())));
        results.add(buildResult(
            invoice,
            "NEGATIVE_AMOUNT",
            ValidationSeverity.WARNING,
            !hasNegative,
            hasNegative ? "Negative amount detected (possible credit note)." : "All monetary amounts are non-negative."
        ));

        // 9. UNUSUAL_AMOUNT (WARNING)
        VendorHistoryStats history = computeVendorHistory(data.getVendorNormalized(), invoice.getId());
        boolean unusualAmount = false;
        String unusualMsg = "Amount is consistent with vendor history.";
        if (history.count() >= MIN_HISTORY_FOR_OUTLIER && data.getTotalAmount() != null && history.stdDev() > 0.0) {
            double totalVal = data.getTotalAmount().doubleValue();
            if (Math.abs(totalVal - history.mean()) > 3.0 * history.stdDev()) {
                unusualAmount = true;
                unusualMsg = "Total differs by more than 3 standard deviations from vendor history.";
            }
        }
        results.add(buildResult(invoice, "UNUSUAL_AMOUNT", ValidationSeverity.WARNING, !unusualAmount, unusualMsg));

        // 10. TAX_RATE_IMPLAUSIBLE (WARNING)
        boolean taxImplausible = false;
        if (data.getSubtotal() != null && data.getSubtotal().compareTo(BigDecimal.ZERO) > 0 && data.getTaxAmount() != null) {
            taxImplausible = data.getTaxAmount().compareTo(data.getSubtotal().multiply(MAX_TAX_RATIO)) > 0;
        }
        results.add(buildResult(
            invoice,
            "TAX_RATE_IMPLAUSIBLE",
            ValidationSeverity.WARNING,
            !taxImplausible,
            taxImplausible ? "Tax exceeds 30 percent of subtotal." : "Tax rate is within expected bounds."
        ));

        return results;
    }

    public AgentValidateRequest.VendorHistorySummary summarizeVendorHistory(String vendorNormalized, String excludeInvoiceId) {
        VendorHistoryStats stats = computeVendorHistory(vendorNormalized, excludeInvoiceId);
        return new AgentValidateRequest.VendorHistorySummary(
            stats.count(),
            stats.count() > 0 ? BigDecimal.valueOf(stats.mean()).setScale(2, RoundingMode.HALF_UP) : null,
            stats.min(),
            stats.max(),
            stats.currencies()
        );
    }

    public List<ValidationResult> mapAgentFindings(Invoice invoice, AgentValidateResult agentResult) {
        List<ValidationResult> mapped = new ArrayList<>();
        if (agentResult == null || agentResult.findings() == null) {
            return mapped;
        }
        for (AgentValidateResult.Finding finding : agentResult.findings()) {
            ValidationSeverity severity = finding.severity() == ValidationSeverity.BLOCKING
                ? ValidationSeverity.WARNING
                : finding.severity();
            mapped.add(buildResult(
                invoice,
                finding.ruleCode(),
                severity,
                finding.passed(),
                finding.message()
            ));
        }
        return mapped;
    }

    public static boolean hasBlockingFailure(List<ValidationResult> results) {
        return results != null && results.stream()
            .anyMatch(r -> r.getSeverity() == ValidationSeverity.BLOCKING && !r.isPassed());
    }

    public static InvoiceStatus decidePostProcessingStatus(
        BigDecimal overallConfidence,
        List<ValidationResult> validationResults,
        AppWorkflowProperties workflowProperties
    ) {
        if (hasBlockingFailure(validationResults)) {
            return InvoiceStatus.NEEDS_REVIEW;
        }
        BigDecimal threshold = workflowProperties.confidenceThreshold() != null
            ? workflowProperties.confidenceThreshold()
            : new BigDecimal("0.90");
        if (overallConfidence == null || overallConfidence.compareTo(threshold) < 0) {
            return InvoiceStatus.NEEDS_REVIEW;
        }
        return workflowProperties.autoApproveEnabled() ? InvoiceStatus.AUTO_APPROVED : InvoiceStatus.NEEDS_REVIEW;
    }

    private VendorHistoryStats computeVendorHistory(String vendorNormalized, String excludeInvoiceId) {
        if (vendorNormalized == null || vendorNormalized.isBlank()) {
            return new VendorHistoryStats(0, 0.0, 0.0, null, null, List.of());
        }
        List<InvoiceData> priors = invoiceDataRepository.findAllByVendorNormalizedAndInvoiceIdNot(
            vendorNormalized, excludeInvoiceId
        );
        List<BigDecimal> totals = priors.stream()
            .map(InvoiceData::getTotalAmount)
            .filter(Objects::nonNull)
            .toList();
        if (totals.isEmpty()) {
            return new VendorHistoryStats(0, 0.0, 0.0, null, null, List.of());
        }

        double sum = totals.stream().mapToDouble(BigDecimal::doubleValue).sum();
        double mean = sum / totals.size();
        double variance = totals.stream()
            .mapToDouble(v -> Math.pow(v.doubleValue() - mean, 2))
            .sum() / totals.size();
        double stdDev = Math.sqrt(variance);
        BigDecimal min = totals.stream().min(BigDecimal::compareTo).orElse(null);
        BigDecimal max = totals.stream().max(BigDecimal::compareTo).orElse(null);
        List<String> currencies = priors.stream()
            .map(InvoiceData::getCurrency)
            .filter(c -> c != null && !c.isBlank())
            .distinct()
            .toList();

        return new VendorHistoryStats(totals.size(), mean, stdDev, min, max, currencies);
    }

    private record VendorHistoryStats(
        int count,
        double mean,
        double stdDev,
        BigDecimal min,
        BigDecimal max,
        List<String> currencies
    ) {
    }

    private static boolean isNegative(BigDecimal value) {
        return value != null && value.compareTo(BigDecimal.ZERO) < 0;
    }

    private static ValidationResult buildResult(
        Invoice invoice,
        String ruleCode,
        ValidationSeverity severity,
        boolean passed,
        String message
    ) {
        ValidationResult r = new ValidationResult();
        r.setInvoice(invoice);
        r.setRuleCode(ruleCode);
        r.setSeverity(severity);
        r.setPassed(passed);
        r.setMessage(message.length() <= 500 ? message : message.substring(0, 500));
        return r;
    }
}
