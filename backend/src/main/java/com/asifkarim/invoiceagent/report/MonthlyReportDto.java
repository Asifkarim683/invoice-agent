package com.asifkarim.invoiceagent.report;

import java.time.Instant;
import java.util.Map;

public record MonthlyReportDto(
    String period,
    Map<String, Object> summary,
    String narrative,
    Instant createdAt
) {
    public static MonthlyReportDto from(MonthlyReport entity) {
        return new MonthlyReportDto(
            entity.getPeriod(),
            entity.getSummaryJson(),
            entity.getNarrative(),
            entity.getCreatedAt()
        );
    }
}
