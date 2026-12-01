package com.asifkarim.invoiceagent.invoice;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface CorrectionRepository extends JpaRepository<Correction, String> {

    List<Correction> findAllByInvoiceIdOrderByCreatedAtDesc(String invoiceId);

    List<Correction> findAllByFieldNameStartingWithOrderByCreatedAtDesc(String fieldPrefix, Pageable pageable);
}
