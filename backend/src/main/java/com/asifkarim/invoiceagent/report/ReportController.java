package com.asifkarim.invoiceagent.report;

import com.asifkarim.invoiceagent.audit.AuditService;
import com.asifkarim.invoiceagent.auth.AuthenticatedUser;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;

@RestController
@RequestMapping("/api/v1/reports")
@PreAuthorize("hasAnyRole('REVIEWER', 'ADMIN')")
public class ReportController {

    private final ReportService reportService;

    public ReportController(ReportService reportService) {
        this.reportService = reportService;
    }

    @GetMapping("/monthly/{period}")
    public MonthlyReportDto getMonthlyReport(@PathVariable String period) {
        return reportService.getMonthlyReport(period);
    }

    @PostMapping("/monthly/{period}")
    public MonthlyReportDto generateMonthlyReport(
        @PathVariable String period,
        @AuthenticationPrincipal AuthenticatedUser currentUser,
        HttpServletRequest servletRequest
    ) {
        return reportService.generateMonthlyReport(period, currentUser, AuditService.extractIp(servletRequest));
    }

    @GetMapping("/export")
    public ResponseEntity<byte[]> exportCsv(
        @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
        @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
        @AuthenticationPrincipal AuthenticatedUser currentUser,
        HttpServletRequest servletRequest
    ) {
        byte[] csvBytes = reportService.exportApprovedCsv(from, to, currentUser, AuditService.extractIp(servletRequest));
        String filename = "invoices-" + from + "-to-" + to + ".csv";
        ContentDisposition disposition = ContentDisposition.attachment()
            .filename(filename, StandardCharsets.UTF_8)
            .build();

        return ResponseEntity.ok()
            .contentType(MediaType.parseMediaType("text/csv; charset=utf-8"))
            .header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
            .header("X-Content-Type-Options", "nosniff")
            .body(csvBytes);
    }
}
