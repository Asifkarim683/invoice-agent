package com.asifkarim.invoiceagent.invoice;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface ValidationResultRepository extends JpaRepository<ValidationResult, String> {

    List<ValidationResult> findAllByInvoiceIdOrderBySeverityAsc(String invoiceId);

    void deleteAllByInvoiceId(String invoiceId);
}
