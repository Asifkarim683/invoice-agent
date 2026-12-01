package com.asifkarim.invoiceagent.report;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface MonthlyReportRepository extends JpaRepository<MonthlyReport, String> {

    Optional<MonthlyReport> findByPeriod(String period);
}
