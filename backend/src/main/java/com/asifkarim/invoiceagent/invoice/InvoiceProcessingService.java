package com.asifkarim.invoiceagent.invoice;

import com.asifkarim.invoiceagent.agent.AgentClient;
import com.asifkarim.invoiceagent.agent.AgentClientException;
import com.asifkarim.invoiceagent.agent.AgentExtractResult;
import com.asifkarim.invoiceagent.agent.AgentName;
import com.asifkarim.invoiceagent.agent.AgentRun;
import com.asifkarim.invoiceagent.agent.AgentRunRepository;
import com.asifkarim.invoiceagent.agent.AgentRunStatus;
import com.asifkarim.invoiceagent.audit.AuditActorType;
import com.asifkarim.invoiceagent.audit.AuditService;
import com.asifkarim.invoiceagent.common.RequestIdFilter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

@Service
public class InvoiceProcessingService {

    private static final Logger log = LoggerFactory.getLogger(InvoiceProcessingService.class);
    private static final String GENERIC_FAILURE_REASON = "Processing failed. You can reprocess or enter data manually.";

    private final InvoiceRepository invoiceRepository;
    private final InvoiceDataRepository invoiceDataRepository;
    private final LineItemRepository lineItemRepository;
    private final AgentRunRepository agentRunRepository;
    private final FileStorageService fileStorageService;
    private final AgentClient agentClient;
    private final AuditService auditService;
    private final TransactionTemplate transactionTemplate;

    public InvoiceProcessingService(
        InvoiceRepository invoiceRepository,
        InvoiceDataRepository invoiceDataRepository,
        LineItemRepository lineItemRepository,
        AgentRunRepository agentRunRepository,
        FileStorageService fileStorageService,
        AgentClient agentClient,
        AuditService auditService,
        TransactionTemplate transactionTemplate
    ) {
        this.invoiceRepository = invoiceRepository;
        this.invoiceDataRepository = invoiceDataRepository;
        this.lineItemRepository = lineItemRepository;
        this.agentRunRepository = agentRunRepository;
        this.fileStorageService = fileStorageService;
        this.agentClient = agentClient;
        this.auditService = auditService;
        this.transactionTemplate = transactionTemplate;
    }

    @Async("invoiceProcessingExecutor")
    public void processInvoiceAsync(String invoiceId, String traceId) {
        if (traceId != null && !traceId.isBlank()) {
            MDC.put(RequestIdFilter.TRACE_ID_KEY, traceId);
        }
        try {
            processInvoiceSync(invoiceId);
        } finally {
            MDC.remove(RequestIdFilter.TRACE_ID_KEY);
        }
    }

    public void processInvoiceSync(String invoiceId) {
        Invoice snapshot = invoiceRepository.findById(invoiceId).orElse(null);
        if (snapshot == null || snapshot.getStatus() != InvoiceStatus.PROCESSING) {
            return;
        }

        Path filePath = fileStorageService.resolveSafe(snapshot.getStoredFilename());
        long startNanos = System.nanoTime();
        try {
            AgentExtractResult extracted = agentClient.extract(
                filePath,
                snapshot.getOriginalFilename(),
                snapshot.getMimeType()
            );
            int durationMs = (int) Math.min(Integer.MAX_VALUE, (System.nanoTime() - startNanos) / 1_000_000L);
            saveExtractionSuccess(invoiceId, extracted, durationMs);
        } catch (AgentClientException ex) {
            int durationMs = (int) Math.min(Integer.MAX_VALUE, (System.nanoTime() - startNanos) / 1_000_000L);
            log.warn("Invoice processing failed invoiceId={} errorCode={}", invoiceId, ex.getErrorCode());
            saveExtractionFailure(invoiceId, durationMs, ex.getErrorCode());
        } catch (Exception ex) {
            int durationMs = (int) Math.min(Integer.MAX_VALUE, (System.nanoTime() - startNanos) / 1_000_000L);
            log.error("Unexpected invoice processing failure invoiceId={} type={}",
                invoiceId, ex.getClass().getSimpleName());
            saveExtractionFailure(invoiceId, durationMs, "PROCESSING_ERROR");
        }
    }

    private void saveExtractionSuccess(String invoiceId, AgentExtractResult extracted, int durationMs) {
        transactionTemplate.executeWithoutResult(status -> {
            Invoice invoice = invoiceRepository.findById(invoiceId).orElse(null);
            if (invoice == null) {
                return;
            }

            InvoiceData data = invoiceDataRepository.findById(invoiceId).orElseGet(() -> {
                InvoiceData created = new InvoiceData();
                created.setInvoice(invoice);
                return created;
            });
            data.setVendorName(extracted.vendorName());
            data.setVendorNormalized(VendorNormalizer.normalize(extracted.vendorName()));
            data.setInvoiceNumber(extracted.invoiceNumber());
            data.setInvoiceDate(parseDateOrNull(extracted.invoiceDate()));
            data.setDueDate(parseDateOrNull(extracted.dueDate()));
            data.setCurrency(extracted.currency());
            data.setSubtotal(extracted.subtotal());
            data.setTaxAmount(extracted.taxAmount());
            data.setTotalAmount(extracted.totalAmount());
            data.setExtractionConfidence(extracted.overallConfidence());
            data.setFieldConfidence(extracted.fieldConfidence());
            invoiceDataRepository.save(data);

            lineItemRepository.deleteAllByInvoiceId(invoiceId);
            lineItemRepository.flush();
            List<AgentExtractResult.AgentLineItem> items = extracted.lineItems() != null
                ? extracted.lineItems()
                : List.of();
            for (AgentExtractResult.AgentLineItem itemDto : items) {
                LineItem item = new LineItem();
                item.setInvoice(invoice);
                item.setLineNo(itemDto.lineNo());
                item.setDescription(itemDto.description());
                item.setQuantity(itemDto.quantity());
                item.setUnitPrice(itemDto.unitPrice());
                item.setLineTotal(itemDto.lineTotal());
                lineItemRepository.save(item);
            }

            invoice.setOverallConfidence(extracted.overallConfidence());
            invoice.setStatus(InvoiceStatus.NEEDS_REVIEW);
            invoice.setStatusReason(null);
            invoiceRepository.save(invoice);

            AgentRun run = new AgentRun();
            run.setInvoice(invoice);
            run.setAgentName(AgentName.EXTRACTION);
            run.setStatus(AgentRunStatus.SUCCESS);
            run.setDurationMs(durationMs);
            run.setModel(extracted.model());
            agentRunRepository.save(run);

            auditService.record(
                AuditActorType.AGENT,
                null,
                "INVOICE_EXTRACTED",
                "invoice",
                invoiceId,
                Map.of("status", InvoiceStatus.NEEDS_REVIEW.name(), "durationMs", durationMs),
                null
            );
        });
    }

    private void saveExtractionFailure(String invoiceId, int durationMs, String errorCode) {
        transactionTemplate.executeWithoutResult(status -> {
            Invoice invoice = invoiceRepository.findById(invoiceId).orElse(null);
            if (invoice == null) {
                return;
            }
            invoice.setStatus(InvoiceStatus.FAILED);
            invoice.setStatusReason(GENERIC_FAILURE_REASON);
            invoiceRepository.save(invoice);

            AgentRun run = new AgentRun();
            run.setInvoice(invoice);
            run.setAgentName(AgentName.EXTRACTION);
            run.setStatus(AgentRunStatus.FAILED);
            run.setDurationMs(durationMs);
            run.setErrorCode(truncateCode(errorCode));
            agentRunRepository.save(run);

            auditService.record(
                AuditActorType.AGENT,
                null,
                "INVOICE_PROCESSING_FAILED",
                "invoice",
                invoiceId,
                Map.of("errorCode", truncateCode(errorCode)),
                null
            );
        });
    }

    private static LocalDate parseDateOrNull(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return LocalDate.parse(value);
        } catch (Exception ex) {
            return null;
        }
    }

    private static String truncateCode(String code) {
        if (code == null || code.isBlank()) {
            return "UNKNOWN_ERROR";
        }
        return code.length() <= 50 ? code : code.substring(0, 50);
    }
}
