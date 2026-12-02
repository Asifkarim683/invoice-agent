package com.asifkarim.invoiceagent.invoice;

import com.asifkarim.invoiceagent.audit.AuditActorType;
import com.asifkarim.invoiceagent.audit.AuditService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;

@Component
public class InvoiceRecoveryRunner implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(InvoiceRecoveryRunner.class);
    private static final long STUCK_MINUTES = 10;

    private final InvoiceRepository invoiceRepository;
    private final AuditService auditService;

    public InvoiceRecoveryRunner(InvoiceRepository invoiceRepository, AuditService auditService) {
        this.invoiceRepository = invoiceRepository;
        this.auditService = auditService;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        recoverStuckInvoices(Instant.now().minus(STUCK_MINUTES, ChronoUnit.MINUTES));
    }

    public int recoverStuckInvoices(Instant cutoff) {
        List<Invoice> stuck = invoiceRepository.findAllByStatusAndUpdatedAtBefore(InvoiceStatus.PROCESSING, cutoff);
        if (stuck.isEmpty()) {
            return 0;
        }
        for (Invoice invoice : stuck) {
            invoice.setStatus(InvoiceStatus.FAILED);
            invoice.setStatusReason("Processing timed out. You can reprocess or enter data manually.");
            invoiceRepository.save(invoice);
            auditService.record(
                AuditActorType.SYSTEM,
                null,
                "INVOICE_RECOVERY_FAILED",
                "invoice",
                invoice.getId(),
                Map.of("reason", "STUCK_IN_PROCESSING"),
                null
            );
        }
        log.warn("Recovered {} stuck PROCESSING invoice(s) to FAILED", stuck.size());
        return stuck.size();
    }
}
