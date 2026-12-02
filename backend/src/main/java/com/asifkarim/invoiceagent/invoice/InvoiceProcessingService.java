package com.asifkarim.invoiceagent.invoice;

import com.asifkarim.invoiceagent.agent.AgentCategorizeRequest;
import com.asifkarim.invoiceagent.agent.AgentCategorizeResult;
import com.asifkarim.invoiceagent.agent.AgentClient;
import com.asifkarim.invoiceagent.agent.AgentClientException;
import com.asifkarim.invoiceagent.agent.AgentExtractResult;
import com.asifkarim.invoiceagent.agent.AgentName;
import com.asifkarim.invoiceagent.agent.AgentRun;
import com.asifkarim.invoiceagent.agent.AgentRunRepository;
import com.asifkarim.invoiceagent.agent.AgentRunStatus;
import com.asifkarim.invoiceagent.agent.AgentValidateRequest;
import com.asifkarim.invoiceagent.agent.AgentValidateResult;
import com.asifkarim.invoiceagent.audit.AuditActorType;
import com.asifkarim.invoiceagent.audit.AuditService;
import com.asifkarim.invoiceagent.category.Category;
import com.asifkarim.invoiceagent.category.CategoryRepository;
import com.asifkarim.invoiceagent.common.RequestIdFilter;
import com.asifkarim.invoiceagent.config.AppWorkflowProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class InvoiceProcessingService {

    private static final Logger log = LoggerFactory.getLogger(InvoiceProcessingService.class);
    private static final String GENERIC_FAILURE_REASON = "Processing failed. You can reprocess or enter data manually.";

    private final InvoiceRepository invoiceRepository;
    private final InvoiceDataRepository invoiceDataRepository;
    private final LineItemRepository lineItemRepository;
    private final ValidationResultRepository validationResultRepository;
    private final CategoryRepository categoryRepository;
    private final CorrectionRepository correctionRepository;
    private final AgentRunRepository agentRunRepository;
    private final FileStorageService fileStorageService;
    private final AgentClient agentClient;
    private final ValidationService validationService;
    private final AuditService auditService;
    private final AppWorkflowProperties workflowProperties;
    private final TransactionTemplate transactionTemplate;

    public InvoiceProcessingService(
        InvoiceRepository invoiceRepository,
        InvoiceDataRepository invoiceDataRepository,
        LineItemRepository lineItemRepository,
        ValidationResultRepository validationResultRepository,
        CategoryRepository categoryRepository,
        CorrectionRepository correctionRepository,
        AgentRunRepository agentRunRepository,
        FileStorageService fileStorageService,
        AgentClient agentClient,
        ValidationService validationService,
        AuditService auditService,
        AppWorkflowProperties workflowProperties,
        TransactionTemplate transactionTemplate
    ) {
        this.invoiceRepository = invoiceRepository;
        this.invoiceDataRepository = invoiceDataRepository;
        this.lineItemRepository = lineItemRepository;
        this.validationResultRepository = validationResultRepository;
        this.categoryRepository = categoryRepository;
        this.correctionRepository = correctionRepository;
        this.agentRunRepository = agentRunRepository;
        this.fileStorageService = fileStorageService;
        this.agentClient = agentClient;
        this.validationService = validationService;
        this.auditService = auditService;
        this.workflowProperties = workflowProperties;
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
        List<AgentRunDraft> runs = new ArrayList<>();
        AgentName activeStage = AgentName.EXTRACTION;
        long stageStart = System.nanoTime();

        try {
            // 1. Extraction
            AgentExtractResult extracted = agentClient.extract(
                filePath,
                snapshot.getOriginalFilename(),
                snapshot.getMimeType()
            );
            runs.add(new AgentRunDraft(AgentName.EXTRACTION, AgentRunStatus.SUCCESS,
                elapsedMs(stageStart), null, extracted.model()));

            // 2. Categorization
            activeStage = AgentName.CATEGORIZATION;
            stageStart = System.nanoTime();
            List<Category> activeCategories = categoryRepository.findAllByIsActiveTrueOrderByNameAsc();
            AgentCategorizeResult categorized = categorizeExtractedItems(extracted, activeCategories);
            runs.add(new AgentRunDraft(AgentName.CATEGORIZATION, AgentRunStatus.SUCCESS,
                elapsedMs(stageStart), null, categorized != null ? categorized.model() : null));

            // 3. LLM consistency check
            activeStage = AgentName.VALIDATION;
            stageStart = System.nanoTime();
            String vendorNormalized = VendorNormalizer.normalize(extracted.vendorName());
            AgentValidateRequest.VendorHistorySummary history =
                validationService.summarizeVendorHistory(vendorNormalized, invoiceId);
            AgentValidateResult agentValidation = runSemanticValidation(extracted, history);
            runs.add(new AgentRunDraft(AgentName.VALIDATION, AgentRunStatus.SUCCESS,
                elapsedMs(stageStart), null, agentValidation != null ? agentValidation.model() : null));

            // 4. Persist results + deterministic validation + status decision in one transaction
            savePipelineSuccess(invoiceId, extracted, categorized, agentValidation, activeCategories, runs);
        } catch (AgentClientException ex) {
            runs.add(new AgentRunDraft(activeStage, AgentRunStatus.FAILED,
                elapsedMs(stageStart), truncateCode(ex.getErrorCode()), null));
            log.warn("Invoice processing failed invoiceId={} stage={} errorCode={}",
                invoiceId, activeStage, ex.getErrorCode());
            savePipelineFailure(invoiceId, runs, ex.getErrorCode());
        } catch (Exception ex) {
            runs.add(new AgentRunDraft(activeStage, AgentRunStatus.FAILED,
                elapsedMs(stageStart), "PROCESSING_ERROR", null));
            log.error("Unexpected invoice processing failure invoiceId={} stage={} type={}",
                invoiceId, activeStage, ex.getClass().getSimpleName());
            savePipelineFailure(invoiceId, runs, "PROCESSING_ERROR");
        }
    }

    private AgentCategorizeResult categorizeExtractedItems(
        AgentExtractResult extracted,
        List<Category> activeCategories
    ) {
        List<AgentExtractResult.AgentLineItem> items = extracted.lineItems() != null
            ? extracted.lineItems()
            : List.of();
        if (items.isEmpty() || activeCategories.isEmpty()) {
            return new AgentCategorizeResult(List.of(), null);
        }

        List<AgentCategorizeRequest.LineItemInput> reqItems = items.stream()
            .map(i -> new AgentCategorizeRequest.LineItemInput(i.lineNo(), i.description(), i.lineTotal()))
            .toList();
        List<AgentCategorizeRequest.CategoryOption> catOptions = activeCategories.stream()
            .map(c -> new AgentCategorizeRequest.CategoryOption(c.getName(), c.getDescription()))
            .toList();

        List<Correction> recent = correctionRepository
            .findAllByFieldNameStartingWithOrderByCreatedAtDesc("line_", PageRequest.of(0, 20));
        List<AgentCategorizeRequest.CorrectionExample> examples = new ArrayList<>();
        for (Correction corr : recent) {
            if (!corr.getFieldName().endsWith(".category") || corr.getNewValue() == null) {
                continue;
            }
            Integer lineNo = parseCorrectionLineNo(corr.getFieldName());
            String invId = corr.getInvoice() != null ? corr.getInvoice().getId() : null;
            if (lineNo == null || invId == null) {
                continue;
            }
            String desc = lineItemRepository.findAllByInvoiceIdOrderByLineNoAsc(invId).stream()
                .filter(li -> li.getLineNo() == lineNo)
                .map(LineItem::getDescription)
                .findFirst()
                .orElse(null);
            if (desc != null) {
                String vendor = invoiceDataRepository.findById(invId)
                    .map(InvoiceData::getVendorName)
                    .orElse(null);
                examples.add(new AgentCategorizeRequest.CorrectionExample(vendor, desc, corr.getNewValue()));
            }
        }

        return agentClient.categorize(new AgentCategorizeRequest(
            extracted.vendorName(),
            reqItems,
            catOptions,
            examples
        ));
    }

    private AgentValidateResult runSemanticValidation(
        AgentExtractResult extracted,
        AgentValidateRequest.VendorHistorySummary history
    ) {
        List<AgentValidateRequest.LineItemInput> items = (extracted.lineItems() != null ? extracted.lineItems() : List.<AgentExtractResult.AgentLineItem>of())
            .stream()
            .map(i -> new AgentValidateRequest.LineItemInput(
                i.lineNo(), i.description(), i.quantity(), i.unitPrice(), i.lineTotal()))
            .toList();

        return agentClient.validate(new AgentValidateRequest(
            extracted.vendorName(),
            extracted.invoiceNumber(),
            extracted.invoiceDate(),
            extracted.dueDate(),
            extracted.currency(),
            extracted.subtotal(),
            extracted.taxAmount(),
            extracted.totalAmount(),
            items,
            history
        ));
    }

    private void savePipelineSuccess(
        String invoiceId,
        AgentExtractResult extracted,
        AgentCategorizeResult categorized,
        AgentValidateResult agentValidation,
        List<Category> activeCategories,
        List<AgentRunDraft> runs
    ) {
        transactionTemplate.executeWithoutResult(status -> {
            Invoice invoice = invoiceRepository.findById(invoiceId).orElse(null);
            if (invoice == null) {
                return;
            }

            Map<String, Category> categoriesByLowerName = activeCategories.stream()
                .collect(Collectors.toMap(c -> c.getName().toLowerCase(Locale.ROOT), Function.identity(), (a, b) -> a));
            Map<Integer, AgentCategorizeResult.CategorizedItem> catByLineNo =
                (categorized != null && categorized.items() != null)
                    ? categorized.items().stream().collect(
                        Collectors.toMap(AgentCategorizeResult.CategorizedItem::lineNo, Function.identity(), (a, b) -> a))
                    : Map.of();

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

            lineItemRepository.deleteAllByInvoiceId(invoiceId);
            lineItemRepository.flush();

            List<LineItem> savedItems = new ArrayList<>();
            Map<String, BigDecimal> spendByCategoryId = new HashMap<>();
            List<AgentExtractResult.AgentLineItem> extractedItems = extracted.lineItems() != null
                ? extracted.lineItems()
                : List.of();
            for (AgentExtractResult.AgentLineItem itemDto : extractedItems) {
                LineItem item = new LineItem();
                item.setInvoice(invoice);
                item.setLineNo(itemDto.lineNo());
                item.setDescription(itemDto.description());
                item.setQuantity(itemDto.quantity());
                item.setUnitPrice(itemDto.unitPrice());
                item.setLineTotal(itemDto.lineTotal());

                AgentCategorizeResult.CategorizedItem catMatch = catByLineNo.get(itemDto.lineNo());
                if (catMatch != null) {
                    Category category = categoriesByLowerName.get(catMatch.categoryName().trim().toLowerCase(Locale.ROOT));
                    if (category != null) {
                        item.setCategory(category);
                        item.setCategoryConfidence(catMatch.confidence());
                        BigDecimal weight = itemDto.lineTotal() != null ? itemDto.lineTotal().abs() : BigDecimal.ONE;
                        spendByCategoryId.merge(category.getId(), weight, BigDecimal::add);
                    }
                }
                savedItems.add(lineItemRepository.save(item));
            }

            if (!spendByCategoryId.isEmpty()) {
                String topCategoryId = spendByCategoryId.entrySet().stream()
                    .max(Map.Entry.comparingByValue())
                    .map(Map.Entry::getKey)
                    .orElse(null);
                if (topCategoryId != null) {
                    activeCategories.stream()
                        .filter(c -> c.getId().equals(topCategoryId))
                        .findFirst()
                        .ifPresent(data::setCategory);
                }
            }
            invoiceDataRepository.save(data);

            List<ValidationResult> allValidations = new ArrayList<>();
            allValidations.addAll(validationService.evaluateDeterministicRules(invoice, data, savedItems));
            allValidations.addAll(validationService.mapAgentFindings(invoice, agentValidation));

            validationResultRepository.deleteAllByInvoiceId(invoiceId);
            validationResultRepository.flush();
            validationResultRepository.saveAll(allValidations);

            InvoiceStatus decidedStatus = ValidationService.decidePostProcessingStatus(
                extracted.overallConfidence(),
                allValidations,
                workflowProperties
            );

            invoice.setOverallConfidence(extracted.overallConfidence());
            invoice.setStatus(decidedStatus);
            invoice.setStatusReason(null);
            invoiceRepository.save(invoice);

            persistAgentRuns(invoice, runs);

            auditService.record(
                AuditActorType.AGENT,
                null,
                "INVOICE_PROCESSED",
                "invoice",
                invoiceId,
                Map.of("status", decidedStatus.name()),
                null
            );
        });
    }

    private void savePipelineFailure(String invoiceId, List<AgentRunDraft> runs, String errorCode) {
        transactionTemplate.executeWithoutResult(status -> {
            Invoice invoice = invoiceRepository.findById(invoiceId).orElse(null);
            if (invoice == null) {
                return;
            }
            invoice.setStatus(InvoiceStatus.FAILED);
            invoice.setStatusReason(GENERIC_FAILURE_REASON);
            invoiceRepository.save(invoice);

            persistAgentRuns(invoice, runs);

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

    private void persistAgentRuns(Invoice invoice, List<AgentRunDraft> drafts) {
        for (AgentRunDraft draft : drafts) {
            AgentRun run = new AgentRun();
            run.setInvoice(invoice);
            run.setAgentName(draft.agentName());
            run.setStatus(draft.status());
            run.setDurationMs(draft.durationMs());
            run.setErrorCode(draft.errorCode());
            run.setModel(draft.model());
            agentRunRepository.save(run);
        }
    }

    private record AgentRunDraft(
        AgentName agentName,
        AgentRunStatus status,
        int durationMs,
        String errorCode,
        String model
    ) {
    }

    private static Integer parseCorrectionLineNo(String fieldName) {
        // Format: line_<no>.category
        if (fieldName == null || !fieldName.startsWith("line_") || !fieldName.endsWith(".category")) {
            return null;
        }
        String numPart = fieldName.substring(5, fieldName.length() - 9);
        try {
            return Integer.parseInt(numPart);
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private static int elapsedMs(long startNanos) {
        return (int) Math.min(Integer.MAX_VALUE, (System.nanoTime() - startNanos) / 1_000_000L);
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
