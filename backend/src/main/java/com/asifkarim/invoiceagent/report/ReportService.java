package com.asifkarim.invoiceagent.report;

import com.asifkarim.invoiceagent.agent.AgentClient;
import com.asifkarim.invoiceagent.agent.AgentClientException;
import com.asifkarim.invoiceagent.agent.AgentName;
import com.asifkarim.invoiceagent.agent.AgentReportRequest;
import com.asifkarim.invoiceagent.agent.AgentReportResult;
import com.asifkarim.invoiceagent.agent.AgentRun;
import com.asifkarim.invoiceagent.agent.AgentRunRepository;
import com.asifkarim.invoiceagent.agent.AgentRunStatus;
import com.asifkarim.invoiceagent.audit.AuditActorType;
import com.asifkarim.invoiceagent.audit.AuditService;
import com.asifkarim.invoiceagent.auth.AuthenticatedUser;
import com.asifkarim.invoiceagent.common.ApiException;
import com.asifkarim.invoiceagent.invoice.Invoice;
import com.asifkarim.invoiceagent.invoice.InvoiceData;
import com.asifkarim.invoiceagent.invoice.InvoiceDataRepository;
import com.asifkarim.invoiceagent.invoice.InvoiceRepository;
import com.asifkarim.invoiceagent.invoice.InvoiceStatus;
import com.asifkarim.invoiceagent.user.User;
import com.asifkarim.invoiceagent.user.UserRepository;
import com.asifkarim.invoiceagent.user.UserRole;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class ReportService {

    private static final int MONTHS_IN_TREND = 6;
    private static final int TOP_VENDORS_LIMIT = 5;

    private final InvoiceRepository invoiceRepository;
    private final InvoiceDataRepository invoiceDataRepository;
    private final MonthlyReportRepository monthlyReportRepository;
    private final UserRepository userRepository;
    private final AgentClient agentClient;
    private final AgentRunRepository agentRunRepository;
    private final AuditService auditService;

    public ReportService(
        InvoiceRepository invoiceRepository,
        InvoiceDataRepository invoiceDataRepository,
        MonthlyReportRepository monthlyReportRepository,
        UserRepository userRepository,
        AgentClient agentClient,
        AgentRunRepository agentRunRepository,
        AuditService auditService
    ) {
        this.invoiceRepository = invoiceRepository;
        this.invoiceDataRepository = invoiceDataRepository;
        this.monthlyReportRepository = monthlyReportRepository;
        this.userRepository = userRepository;
        this.agentClient = agentClient;
        this.agentRunRepository = agentRunRepository;
        this.auditService = auditService;
    }

    @Transactional(readOnly = true)
    public DashboardSummaryDto getDashboardSummary(AuthenticatedUser currentUser, String monthParam) {
        YearMonth targetMonth = parseYearMonthOrCurrent(monthParam);
        List<Invoice> visibleInvoices = currentUser.role() == UserRole.USER
            ? invoiceRepository.findAll((root, q, cb) -> cb.equal(root.get("uploadedBy").get("id"), currentUser.id()))
            : invoiceRepository.findAll();

        Map<String, InvoiceData> dataByInvoiceId = loadDataMap(visibleInvoices);

        BigDecimal totalSpend = BigDecimal.ZERO;
        long invoicesProcessed = 0;
        long autoApprovedInMonth = 0;
        long awaitingReview = 0;

        Map<String, BigDecimal> categoryAmountMap = new HashMap<>();
        Map<String, String> categoryIdByName = new HashMap<>();
        Map<String, BigDecimal> vendorAmountMap = new HashMap<>();
        Map<String, Long> vendorCountMap = new HashMap<>();

        Map<YearMonth, BigDecimal> spendByMonthMap = new LinkedHashMap<>();
        for (int i = MONTHS_IN_TREND - 1; i >= 0; i--) {
            spendByMonthMap.put(targetMonth.minusMonths(i), BigDecimal.ZERO);
        }

        for (Invoice inv : visibleInvoices) {
            if (inv.getStatus() == InvoiceStatus.NEEDS_REVIEW) {
                awaitingReview++;
            }

            InvoiceData data = dataByInvoiceId.get(inv.getId());
            LocalDate effDate = effectiveDate(inv, data);
            YearMonth invMonth = YearMonth.from(effDate);
            boolean isApproved = isApprovedStatus(inv.getStatus());
            BigDecimal amount = (data != null && data.getTotalAmount() != null)
                ? data.getTotalAmount()
                : BigDecimal.ZERO;

            if (isApproved && spendByMonthMap.containsKey(invMonth)) {
                spendByMonthMap.merge(invMonth, amount, BigDecimal::add);
            }

            if (invMonth.equals(targetMonth)) {
                if (inv.getStatus() != InvoiceStatus.UPLOADED && inv.getStatus() != InvoiceStatus.PROCESSING) {
                    invoicesProcessed++;
                }
                if (inv.getStatus() == InvoiceStatus.AUTO_APPROVED) {
                    autoApprovedInMonth++;
                }
                if (isApproved) {
                    totalSpend = totalSpend.add(amount);
                    String catName = (data != null && data.getCategory() != null)
                        ? data.getCategory().getName()
                        : "Uncategorized";
                    String catId = (data != null && data.getCategory() != null)
                        ? data.getCategory().getId()
                        : null;
                    if (catId != null) {
                        categoryIdByName.putIfAbsent(catName, catId);
                    }
                    categoryAmountMap.merge(catName, amount, BigDecimal::add);

                    String vendor = (data != null && data.getVendorName() != null && !data.getVendorName().isBlank())
                        ? data.getVendorName().trim()
                        : "Unknown vendor";
                    vendorAmountMap.merge(vendor, amount, BigDecimal::add);
                    vendorCountMap.merge(vendor, 1L, Long::sum);
                }
            }
        }

        double autoApprovedRate = invoicesProcessed == 0
            ? 0.0
            : BigDecimal.valueOf((double) autoApprovedInMonth / invoicesProcessed)
                .setScale(4, RoundingMode.HALF_UP)
                .doubleValue();

        List<DashboardSummaryDto.CategorySpend> spendByCategory = categoryAmountMap.entrySet().stream()
            .sorted(Map.Entry.<String, BigDecimal>comparingByValue().reversed())
            .map(e -> new DashboardSummaryDto.CategorySpend(
                categoryIdByName.get(e.getKey()),
                e.getKey(),
                e.getValue().setScale(2, RoundingMode.HALF_UP)
            ))
            .toList();

        List<DashboardSummaryDto.MonthlySpend> spendByMonth = spendByMonthMap.entrySet().stream()
            .map(e -> new DashboardSummaryDto.MonthlySpend(
                e.getKey().toString(),
                e.getValue().setScale(2, RoundingMode.HALF_UP)
            ))
            .toList();

        List<DashboardSummaryDto.VendorSpend> topVendors = vendorAmountMap.entrySet().stream()
            .sorted(Map.Entry.<String, BigDecimal>comparingByValue().reversed())
            .limit(TOP_VENDORS_LIMIT)
            .map(e -> new DashboardSummaryDto.VendorSpend(
                e.getKey(),
                e.getValue().setScale(2, RoundingMode.HALF_UP),
                vendorCountMap.getOrDefault(e.getKey(), 0L)
            ))
            .toList();

        return new DashboardSummaryDto(
            targetMonth.toString(),
            totalSpend.setScale(2, RoundingMode.HALF_UP),
            invoicesProcessed,
            awaitingReview,
            autoApprovedRate,
            spendByCategory,
            spendByMonth,
            topVendors
        );
    }

    @Transactional(readOnly = true)
    public MonthlyReportDto getMonthlyReport(String period) {
        YearMonth targetMonth = parseStrictPeriod(period);
        MonthlyReport report = monthlyReportRepository.findByPeriod(targetMonth.toString())
            .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Monthly report not found."));
        return MonthlyReportDto.from(report);
    }

    @Transactional
    public MonthlyReportDto generateMonthlyReport(
        String period,
        AuthenticatedUser actor,
        String ipAddress
    ) {
        YearMonth targetMonth = parseStrictPeriod(period);
        YearMonth previousMonth = targetMonth.minusMonths(1);
        User generator = userRepository.findById(actor.id())
            .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "UNAUTHORIZED", "Authentication is required."));

        List<Invoice> allInvoices = invoiceRepository.findAll();
        Map<String, InvoiceData> dataByInvoiceId = loadDataMap(allInvoices);

        BigDecimal totalSpend = BigDecimal.ZERO;
        BigDecimal previousSpend = BigDecimal.ZERO;
        long approvedCount = 0;
        long autoApprovedCount = 0;
        long needsReviewCount = 0;
        long rejectedCount = 0;

        Map<String, BigDecimal> catAmountMap = new HashMap<>();
        Map<String, Long> catCountMap = new HashMap<>();
        Map<String, BigDecimal> vendorAmountMap = new HashMap<>();
        Map<String, Long> vendorCountMap = new HashMap<>();

        for (Invoice inv : allInvoices) {
            InvoiceData data = dataByInvoiceId.get(inv.getId());
            YearMonth invMonth = YearMonth.from(effectiveDate(inv, data));
            BigDecimal amount = (data != null && data.getTotalAmount() != null)
                ? data.getTotalAmount()
                : BigDecimal.ZERO;
            boolean approved = isApprovedStatus(inv.getStatus());

            if (invMonth.equals(previousMonth) && approved) {
                previousSpend = previousSpend.add(amount);
            }

            if (!invMonth.equals(targetMonth)) {
                continue;
            }

            switch (inv.getStatus()) {
                case APPROVED -> approvedCount++;
                case AUTO_APPROVED -> autoApprovedCount++;
                case NEEDS_REVIEW -> needsReviewCount++;
                case REJECTED -> rejectedCount++;
                default -> {
                }
            }

            if (approved) {
                totalSpend = totalSpend.add(amount);
                String catName = (data != null && data.getCategory() != null)
                    ? data.getCategory().getName()
                    : "Uncategorized";
                catAmountMap.merge(catName, amount, BigDecimal::add);
                catCountMap.merge(catName, 1L, Long::sum);

                String vendor = (data != null && data.getVendorName() != null && !data.getVendorName().isBlank())
                    ? data.getVendorName().trim()
                    : "Unknown vendor";
                vendorAmountMap.merge(vendor, amount, BigDecimal::add);
                vendorCountMap.merge(vendor, 1L, Long::sum);
            }
        }

        List<AgentReportRequest.CategoryBreakdown> categoryBreakdowns = catAmountMap.entrySet().stream()
            .sorted(Map.Entry.<String, BigDecimal>comparingByValue().reversed())
            .map(e -> new AgentReportRequest.CategoryBreakdown(
                e.getKey(),
                e.getValue().setScale(2, RoundingMode.HALF_UP),
                catCountMap.getOrDefault(e.getKey(), 0L)
            ))
            .toList();

        List<AgentReportRequest.VendorBreakdown> vendorBreakdowns = vendorAmountMap.entrySet().stream()
            .sorted(Map.Entry.<String, BigDecimal>comparingByValue().reversed())
            .limit(TOP_VENDORS_LIMIT)
            .map(e -> new AgentReportRequest.VendorBreakdown(
                e.getKey(),
                e.getValue().setScale(2, RoundingMode.HALF_UP),
                vendorCountMap.getOrDefault(e.getKey(), 0L)
            ))
            .toList();

        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("period", targetMonth.toString());
        summary.put("currency", "USD");
        summary.put("totalSpend", totalSpend.setScale(2, RoundingMode.HALF_UP));
        summary.put("previousMonthSpend", previousSpend.setScale(2, RoundingMode.HALF_UP));
        summary.put("approvedCount", approvedCount);
        summary.put("autoApprovedCount", autoApprovedCount);
        summary.put("needsReviewCount", needsReviewCount);
        summary.put("rejectedCount", rejectedCount);
        summary.put("byCategory", categoryBreakdowns.stream()
            .map(c -> Map.of("category", c.category(), "amount", c.amount(), "invoiceCount", c.invoiceCount()))
            .toList());
        summary.put("topVendors", vendorBreakdowns.stream()
            .map(v -> Map.of("vendor", v.vendor(), "amount", v.amount(), "invoiceCount", v.invoiceCount()))
            .toList());

        String narrative = invokeReportAgent(new AgentReportRequest(
            targetMonth.toString(),
            "USD",
            totalSpend.setScale(2, RoundingMode.HALF_UP),
            approvedCount,
            autoApprovedCount,
            needsReviewCount,
            rejectedCount,
            previousSpend.setScale(2, RoundingMode.HALF_UP),
            categoryBreakdowns,
            vendorBreakdowns
        ));

        MonthlyReport report = monthlyReportRepository.findByPeriod(targetMonth.toString())
            .orElseGet(MonthlyReport::new);
        report.setPeriod(targetMonth.toString());
        report.setSummaryJson(summary);
        report.setNarrative(narrative);
        report.setGeneratedBy(generator);
        report = monthlyReportRepository.save(report);

        auditService.record(
            AuditActorType.USER,
            actor.id(),
            "REPORT_GENERATED",
            "monthly_report",
            report.getId(),
            Map.of("period", report.getPeriod(), "hasNarrative", narrative != null),
            ipAddress
        );

        return MonthlyReportDto.from(report);
    }

    @Transactional(readOnly = true)
    public byte[] exportApprovedCsv(
        LocalDate from,
        LocalDate to,
        AuthenticatedUser actor,
        String ipAddress
    ) {
        if (from == null || to == null || from.isAfter(to)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR",
                "Valid 'from' and 'to' dates are required.");
        }

        List<Invoice> allInvoices = invoiceRepository.findAll();
        Map<String, InvoiceData> dataByInvoiceId = loadDataMap(allInvoices);

        record ExportRow(Invoice inv, InvoiceData data, LocalDate effDate) {}
        List<ExportRow> matching = new ArrayList<>();
        for (Invoice inv : allInvoices) {
            if (!isApprovedStatus(inv.getStatus())) {
                continue;
            }
            InvoiceData data = dataByInvoiceId.get(inv.getId());
            LocalDate effDate = effectiveDate(inv, data);
            if (!effDate.isBefore(from) && !effDate.isAfter(to)) {
                matching.add(new ExportRow(inv, data, effDate));
            }
        }

        matching.sort(Comparator.comparing(ExportRow::effDate).thenComparing(r -> r.inv().getCreatedAt()));

        StringBuilder csv = new StringBuilder();
        csv.append("Invoice ID,Vendor,Invoice Number,Invoice Date,Due Date,Currency,Subtotal,Tax Amount,Total Amount,Category,Status,Uploaded By,Reviewed By,Reviewed At\n");

        for (ExportRow row : matching) {
            Invoice inv = row.inv();
            InvoiceData data = row.data();
            String[] cols = new String[] {
                inv.getId(),
                data != null ? data.getVendorName() : null,
                data != null ? data.getInvoiceNumber() : null,
                data != null && data.getInvoiceDate() != null ? data.getInvoiceDate().toString() : null,
                data != null && data.getDueDate() != null ? data.getDueDate().toString() : null,
                data != null ? data.getCurrency() : null,
                data != null && data.getSubtotal() != null ? data.getSubtotal().toPlainString() : null,
                data != null && data.getTaxAmount() != null ? data.getTaxAmount().toPlainString() : null,
                data != null && data.getTotalAmount() != null ? data.getTotalAmount().toPlainString() : null,
                data != null && data.getCategory() != null ? data.getCategory().getName() : null,
                inv.getStatus().name(),
                inv.getUploadedBy().getFullName(),
                inv.getReviewedBy() != null ? inv.getReviewedBy().getFullName() : null,
                inv.getReviewedAt() != null ? inv.getReviewedAt().toString() : null
            };
            for (int i = 0; i < cols.length; i++) {
                if (i > 0) {
                    csv.append(',');
                }
                csv.append(escapeCsvCell(cols[i]));
            }
            csv.append('\n');
        }

        auditService.record(
            AuditActorType.USER,
            actor.id(),
            "REPORT_EXPORTED",
            "report_export",
            null,
            Map.of("from", from.toString(), "to", to.toString(), "rowCount", matching.size()),
            ipAddress
        );

        return csv.toString().getBytes(StandardCharsets.UTF_8);
    }

    private String invokeReportAgent(AgentReportRequest request) {
        long startNs = System.nanoTime();
        AgentRun run = new AgentRun();
        run.setInvoice(null);
        run.setAgentName(AgentName.REPORT);

        try {
            AgentReportResult res = agentClient.generateReport(request);
            run.setStatus(AgentRunStatus.SUCCESS);
            run.setModel(res.model());
            run.setDurationMs((int) ((System.nanoTime() - startNs) / 1_000_000L));
            agentRunRepository.save(run);
            return res.narrative();
        } catch (AgentClientException ex) {
            run.setStatus(AgentRunStatus.FAILED);
            run.setErrorCode(ex.getErrorCode());
            run.setDurationMs((int) ((System.nanoTime() - startNs) / 1_000_000L));
            agentRunRepository.save(run);
            return null;
        }
    }

    private Map<String, InvoiceData> loadDataMap(List<Invoice> invoices) {
        if (invoices.isEmpty()) {
            return Map.of();
        }
        List<String> ids = invoices.stream().map(Invoice::getId).toList();
        return invoiceDataRepository.findAllById(ids).stream()
            .filter(Objects::nonNull)
            .collect(Collectors.toMap(InvoiceData::getInvoiceId, Function.identity()));
    }

    private static boolean isApprovedStatus(InvoiceStatus status) {
        return status == InvoiceStatus.APPROVED || status == InvoiceStatus.AUTO_APPROVED;
    }

    private static LocalDate effectiveDate(Invoice inv, InvoiceData data) {
        if (data != null && data.getInvoiceDate() != null) {
            return data.getInvoiceDate();
        }
        return inv.getCreatedAt().atZone(ZoneOffset.UTC).toLocalDate();
    }

    private static YearMonth parseYearMonthOrCurrent(String monthParam) {
        if (monthParam == null || monthParam.isBlank()) {
            return YearMonth.now(ZoneOffset.UTC);
        }
        return parseStrictPeriod(monthParam);
    }

    private static YearMonth parseStrictPeriod(String period) {
        if (period == null || !period.matches("^\\d{4}-\\d{2}$")) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_PERIOD",
                "Period must be in YYYY-MM format.");
        }
        try {
            return YearMonth.parse(period);
        } catch (DateTimeParseException ex) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_PERIOD",
                "Period must be a valid YYYY-MM month.");
        }
    }

    private static String escapeCsvCell(String raw) {
        if (raw == null || raw.isEmpty()) {
            return "\"\"";
        }
        char first = raw.charAt(0);
        String sanitized = (first == '=' || first == '+' || first == '-' || first == '@'
            || first == '\t' || first == '\r')
            ? "'" + raw
            : raw;
        return "\"" + sanitized.replace("\"", "\"\"") + "\"";
    }
}
