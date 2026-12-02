package com.asifkarim.invoiceagent.report;

import com.asifkarim.invoiceagent.auth.AuthenticatedUser;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/dashboard")
public class DashboardController {

    private final ReportService reportService;

    public DashboardController(ReportService reportService) {
        this.reportService = reportService;
    }

    @GetMapping("/summary")
    public DashboardSummaryDto summary(
        @AuthenticationPrincipal AuthenticatedUser currentUser,
        @RequestParam(required = false) String month
    ) {
        return reportService.getDashboardSummary(currentUser, month);
    }
}
