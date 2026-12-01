package com.asifkarim.invoiceagent.invoice;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface InvoiceRepository extends JpaRepository<Invoice, String>, JpaSpecificationExecutor<Invoice> {

    Optional<Invoice> findByIdAndUploadedById(String id, String uploadedById);

    Page<Invoice> findAllByStatusOrderByCreatedAtAsc(InvoiceStatus status, Pageable pageable);

    List<Invoice> findAllByStatusAndUpdatedAtBefore(InvoiceStatus status, Instant cutoff);

    boolean existsByFileSha256AndIdNot(String fileSha256, String excludeInvoiceId);
}
