package com.asifkarim.invoiceagent.invoice;

import com.asifkarim.invoiceagent.agent.AgentRun;
import com.asifkarim.invoiceagent.agent.AgentRunRepository;
import com.asifkarim.invoiceagent.audit.AuditActorType;
import com.asifkarim.invoiceagent.audit.AuditLog;
import com.asifkarim.invoiceagent.audit.AuditLogRepository;
import com.asifkarim.invoiceagent.audit.AuditService;
import com.asifkarim.invoiceagent.auth.AuthenticatedUser;
import com.asifkarim.invoiceagent.category.Category;
import com.asifkarim.invoiceagent.category.CategoryRepository;
import com.asifkarim.invoiceagent.common.ApiException;
import com.asifkarim.invoiceagent.common.RequestIdFilter;
import com.asifkarim.invoiceagent.config.AppStorageProperties;
import com.asifkarim.invoiceagent.user.User;
import com.asifkarim.invoiceagent.user.UserRepository;
import com.asifkarim.invoiceagent.user.UserRole;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.criteria.Subquery;
import org.slf4j.MDC;
import org.springframework.core.io.Resource;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.multipart.MultipartFile;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class InvoiceService {

    private final InvoiceRepository invoiceRepository;
    private final InvoiceDataRepository invoiceDataRepository;
    private final LineItemRepository lineItemRepository;
    private final ValidationResultRepository validationResultRepository;
    private final CategoryRepository categoryRepository;
    private final CorrectionRepository correctionRepository;
    private final UserRepository userRepository;
    private final FileStorageService fileStorageService;
    private final InvoiceProcessingService processingService;
    private final ValidationService validationService;
    private final AuditService auditService;
    private final AuditLogRepository auditLogRepository;
    private final AgentRunRepository agentRunRepository;
    private final AppStorageProperties storageProperties;
    private final EntityManager entityManager;

    public InvoiceService(
        InvoiceRepository invoiceRepository,
        InvoiceDataRepository invoiceDataRepository,
        LineItemRepository lineItemRepository,
        ValidationResultRepository validationResultRepository,
        CategoryRepository categoryRepository,
        CorrectionRepository correctionRepository,
        UserRepository userRepository,
        FileStorageService fileStorageService,
        InvoiceProcessingService processingService,
        ValidationService validationService,
        AuditService auditService,
        AuditLogRepository auditLogRepository,
        AgentRunRepository agentRunRepository,
        AppStorageProperties storageProperties,
        EntityManager entityManager
    ) {
        this.invoiceRepository = invoiceRepository;
        this.invoiceDataRepository = invoiceDataRepository;
        this.lineItemRepository = lineItemRepository;
        this.validationResultRepository = validationResultRepository;
        this.categoryRepository = categoryRepository;
        this.correctionRepository = correctionRepository;
        this.userRepository = userRepository;
        this.fileStorageService = fileStorageService;
        this.processingService = processingService;
        this.validationService = validationService;
        this.auditService = auditService;
        this.auditLogRepository = auditLogRepository;
        this.agentRunRepository = agentRunRepository;
        this.storageProperties = storageProperties;
        this.entityManager = entityManager;
    }

    public record LoadedInvoiceFile(Resource resource, String mimeType, String originalFilename) {
    }

    @Transactional
    public List<UploadResultDto> uploadBatch(
        List<MultipartFile> files,
        AuthenticatedUser currentUser,
        String ipAddress
    ) {
        int maxBatch = storageProperties.maxFilesPerBatch() > 0 ? storageProperties.maxFilesPerBatch() : 10;
        if (files == null || files.isEmpty()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "At least one file is required.");
        }
        if (files.size() > maxBatch) {
            throw new ApiException(
                HttpStatus.BAD_REQUEST,
                "BATCH_LIMIT_EXCEEDED",
                "You can upload at most " + maxBatch + " files per batch."
            );
        }

        User uploader = userRepository.findById(currentUser.id())
            .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "UNAUTHORIZED", "Authentication is required."));

        List<UploadResultDto> results = new ArrayList<>();
        List<String> acceptedInvoiceIds = new ArrayList<>();
        List<String> storedFilesForRollback = new ArrayList<>();

        try {
            for (MultipartFile file : files) {
                String safeName = FileStorageService.sanitizeFilename(file != null ? file.getOriginalFilename() : null);
                try {
                    FileStorageService.StoredFile stored = fileStorageService.store(file);
                    storedFilesForRollback.add(stored.storedFilename());

                    Invoice invoice = new Invoice();
                    invoice.setUploadedBy(uploader);
                    invoice.setOriginalFilename(stored.originalFilename());
                    invoice.setStoredFilename(stored.storedFilename());
                    invoice.setMimeType(stored.mimeType());
                    invoice.setFileSizeBytes(stored.fileSizeBytes());
                    invoice.setFileSha256(stored.sha256Hex());
                    invoice.setStatus(InvoiceStatus.PROCESSING);
                    invoice = invoiceRepository.save(invoice);

                    auditService.record(
                        AuditActorType.USER,
                        currentUser.id(),
                        "INVOICE_UPLOADED",
                        "invoice",
                        invoice.getId(),
                        Map.of("mimeType", stored.mimeType(), "sizeBytes", stored.fileSizeBytes()),
                        ipAddress
                    );

                    acceptedInvoiceIds.add(invoice.getId());
                    results.add(new UploadResultDto(stored.originalFilename(), true, invoice.getId(), null));
                } catch (FileStorageService.FileValidationException ex) {
                    results.add(new UploadResultDto(safeName, false, null, ex.getMessage()));
                }
            }
        } catch (RuntimeException ex) {
            for (String storedName : storedFilesForRollback) {
                fileStorageService.deleteIfExists(storedName);
            }
            throw ex;
        }

        String traceId = MDC.get(RequestIdFilter.TRACE_ID_KEY);
        if (!acceptedInvoiceIds.isEmpty()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    for (String invoiceId : acceptedInvoiceIds) {
                        processingService.processInvoiceAsync(invoiceId, traceId);
                    }
                }
            });
        }

        return results;
    }

    @Transactional(readOnly = true)
    public InvoicePageDto listInvoices(
        AuthenticatedUser currentUser,
        int page,
        int size,
        InvoiceStatus status,
        String query,
        String categoryId,
        LocalDate from,
        LocalDate to,
        String sort
    ) {
        int safePage = Math.max(0, page);
        int safeSize = Math.min(Math.max(1, size), 100);

        Specification<Invoice> spec = (root, criteriaQuery, cb) -> {
            List<Predicate> predicates = new ArrayList<>();

            if (currentUser.role() == UserRole.USER) {
                predicates.add(cb.equal(root.get("uploadedBy").get("id"), currentUser.id()));
            }
            if (status != null) {
                predicates.add(cb.equal(root.get("status"), status));
            }

            boolean hasDataFilter = (query != null && !query.isBlank())
                || (categoryId != null && !categoryId.isBlank())
                || from != null
                || to != null;
            if (hasDataFilter) {
                Subquery<String> sub = criteriaQuery.subquery(String.class);
                Root<InvoiceData> dataRoot = sub.from(InvoiceData.class);
                List<Predicate> dataPredicates = new ArrayList<>();
                dataPredicates.add(cb.equal(dataRoot.get("invoiceId"), root.get("id")));

                if (query != null && !query.isBlank()) {
                    String pattern = "%" + query.trim().toLowerCase(Locale.ROOT) + "%";
                    dataPredicates.add(cb.or(
                        cb.like(cb.lower(dataRoot.get("vendorName")), pattern),
                        cb.like(cb.lower(dataRoot.get("invoiceNumber")), pattern)
                    ));
                }
                if (categoryId != null && !categoryId.isBlank()) {
                    dataPredicates.add(cb.equal(dataRoot.get("category").get("id"), categoryId));
                }
                if (from != null) {
                    dataPredicates.add(cb.greaterThanOrEqualTo(dataRoot.get("invoiceDate"), from));
                }
                if (to != null) {
                    dataPredicates.add(cb.lessThanOrEqualTo(dataRoot.get("invoiceDate"), to));
                }

                sub.select(dataRoot.get("invoiceId")).where(dataPredicates.toArray(Predicate[]::new));
                predicates.add(cb.exists(sub));
            }

            return cb.and(predicates.toArray(Predicate[]::new));
        };

        Sort.Direction direction = "asc".equalsIgnoreCase(sort) ? Sort.Direction.ASC : Sort.Direction.DESC;
        Page<Invoice> pageResult = invoiceRepository.findAll(
            spec,
            PageRequest.of(safePage, safeSize, Sort.by(direction, "createdAt"))
        );

        List<String> ids = pageResult.getContent().stream().map(Invoice::getId).toList();
        Map<String, InvoiceData> dataByInvoiceId = ids.isEmpty()
            ? Map.of()
            : invoiceDataRepository.findAllById(ids).stream()
                .collect(Collectors.toMap(InvoiceData::getInvoiceId, Function.identity()));
        Map<String, Long> blockingCountsByInvoiceId = ids.isEmpty()
            ? Map.of()
            : validationResultRepository.findAllByInvoiceIdInAndSeverityAndPassedFalse(ids, ValidationSeverity.BLOCKING)
                .stream()
                .collect(Collectors.groupingBy(r -> r.getInvoice().getId(), Collectors.counting()));

        List<InvoiceSummaryDto> content = pageResult.getContent().stream()
            .map(inv -> toSummary(inv, dataByInvoiceId.get(inv.getId()), blockingCountsByInvoiceId.getOrDefault(inv.getId(), 0L)))
            .toList();

        return new InvoicePageDto(
            content,
            pageResult.getNumber(),
            pageResult.getSize(),
            pageResult.getTotalElements(),
            pageResult.getTotalPages()
        );
    }

    @Transactional(readOnly = true)
    public InvoiceDetailDto getInvoiceDetail(String invoiceId, AuthenticatedUser currentUser) {
        Invoice invoice = findAuthorizedInvoice(invoiceId, currentUser);
        InvoiceData data = invoiceDataRepository.findById(invoiceId).orElse(null);
        List<LineItemDto> lineItems = lineItemRepository.findAllByInvoiceIdOrderByLineNoAsc(invoiceId)
            .stream()
            .map(LineItemDto::from)
            .toList();
        List<ValidationResultDto> validations = validationResultRepository.findAllByInvoiceIdOrderBySeverityAsc(invoiceId)
            .stream()
            .map(ValidationResultDto::from)
            .toList();

        return new InvoiceDetailDto(
            invoice.getId(),
            invoice.getStatus(),
            data != null ? data.getVendorName() : null,
            data != null ? data.getInvoiceNumber() : null,
            data != null ? data.getInvoiceDate() : null,
            data != null ? data.getTotalAmount() : null,
            data != null ? data.getCurrency() : null,
            (data != null && data.getCategory() != null) ? data.getCategory().getName() : null,
            invoice.getOverallConfidence(),
            invoice.getUploadedBy().getFullName(),
            invoice.getCreatedAt(),
            data != null ? data.getDueDate() : null,
            data != null ? data.getSubtotal() : null,
            data != null ? data.getTaxAmount() : null,
            data != null ? data.getFieldConfidence() : null,
            invoice.getStatusReason(),
            lineItems,
            validations,
            invoice.getVersion(),
            invoice.getUploadedBy().getId(),
            invoice.getMimeType(),
            invoice.getOriginalFilename()
        );
    }

    @Transactional(readOnly = true)
    public List<InvoiceHistoryItemDto> getInvoiceHistory(String invoiceId, AuthenticatedUser currentUser) {
        findAuthorizedInvoice(invoiceId, currentUser);
        List<InvoiceHistoryItemDto> entries = new ArrayList<>();

        for (AuditLog log : auditLogRepository.findAllByEntityTypeAndEntityIdOrderByCreatedAtDesc("invoice", invoiceId)) {
            String detailsText = log.getDetails() != null && !log.getDetails().isEmpty()
                ? log.getDetails().entrySet().stream()
                    .map(e -> e.getKey() + ": " + e.getValue())
                    .collect(Collectors.joining(", "))
                : "";
            entries.add(new InvoiceHistoryItemDto(
                log.getCreatedAt(),
                "AUDIT",
                log.getActorType().name(),
                log.getAction(),
                detailsText
            ));
        }

        for (Correction correction : correctionRepository.findAllByInvoiceIdOrderByCreatedAtDesc(invoiceId)) {
            String actor = correction.getCorrectedBy() != null ? correction.getCorrectedBy().getFullName() : "Reviewer";
            entries.add(new InvoiceHistoryItemDto(
                correction.getCreatedAt(),
                "CORRECTION",
                actor,
                "Field corrected: " + correction.getFieldName(),
                (correction.getOldValue() != null ? correction.getOldValue() : "empty")
                    + " -> "
                    + (correction.getNewValue() != null ? correction.getNewValue() : "empty")
            ));
        }

        for (AgentRun run : agentRunRepository.findAllByInvoiceIdOrderByCreatedAtAsc(invoiceId)) {
            StringBuilder detail = new StringBuilder();
            detail.append(run.getStatus().name()).append(" (").append(run.getDurationMs()).append(" ms)");
            if (run.getModel() != null && !run.getModel().isBlank()) {
                detail.append(" - ").append(run.getModel());
            }
            if (run.getErrorCode() != null && !run.getErrorCode().isBlank()) {
                detail.append(" [").append(run.getErrorCode()).append("]");
            }
            entries.add(new InvoiceHistoryItemDto(
                run.getCreatedAt(),
                "AGENT_RUN",
                "AGENT",
                run.getAgentName().name() + " agent",
                detail.toString()
            ));
        }

        entries.sort(java.util.Comparator.comparing(InvoiceHistoryItemDto::timestamp,
            java.util.Comparator.nullsLast(java.util.Comparator.reverseOrder())));
        return entries;
    }

    @Transactional(readOnly = true)
    public LoadedInvoiceFile loadInvoiceFile(String invoiceId, AuthenticatedUser currentUser) {
        Invoice invoice = findAuthorizedInvoice(invoiceId, currentUser);
        Resource resource = fileStorageService.loadAsResource(invoice.getStoredFilename());
        if (resource == null) {
            throw new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Invoice file not found.");
        }
        return new LoadedInvoiceFile(resource, invoice.getMimeType(), invoice.getOriginalFilename());
    }

    @Transactional
    public InvoiceDetailDto updateInvoiceData(
        String invoiceId,
        CorrectionRequest request,
        AuthenticatedUser currentUser,
        String ipAddress
    ) {
        Invoice invoice = invoiceRepository.findById(invoiceId)
            .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Invoice not found."));

        if (invoice.getStatus() == InvoiceStatus.APPROVED
            || invoice.getStatus() == InvoiceStatus.REJECTED
            || invoice.getStatus() == InvoiceStatus.PROCESSING) {
            throw new ApiException(
                HttpStatus.CONFLICT,
                "INVOICE_LOCKED",
                "Cannot edit an invoice in status " + invoice.getStatus().name() + "."
            );
        }

        if (!Objects.equals(invoice.getVersion(), request.version())) {
            throw new ApiException(
                HttpStatus.CONFLICT,
                "VERSION_CONFLICT",
                "This invoice was changed by someone else. Reload to continue."
            );
        }

        User editor = userRepository.findById(currentUser.id())
            .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "UNAUTHORIZED", "Authentication is required."));

        InvoiceData data = invoiceDataRepository.findById(invoiceId).orElseGet(() -> {
            InvoiceData created = new InvoiceData();
            created.setInvoice(invoice);
            return created;
        });

        List<Correction> corrections = new ArrayList<>();
        recordCorrectionIfChanged(corrections, invoice, editor, "vendor_name", data.getVendorName(), request.vendorName());
        recordCorrectionIfChanged(corrections, invoice, editor, "invoice_number", data.getInvoiceNumber(), request.invoiceNumber());
        recordCorrectionIfChanged(corrections, invoice, editor, "invoice_date", str(data.getInvoiceDate()), str(request.invoiceDate()));
        recordCorrectionIfChanged(corrections, invoice, editor, "due_date", str(data.getDueDate()), str(request.dueDate()));
        recordCorrectionIfChanged(corrections, invoice, editor, "currency", data.getCurrency(), request.currency());
        recordCorrectionIfChanged(corrections, invoice, editor, "subtotal", str(data.getSubtotal()), str(request.subtotal()));
        recordCorrectionIfChanged(corrections, invoice, editor, "tax_amount", str(data.getTaxAmount()), str(request.taxAmount()));
        recordCorrectionIfChanged(corrections, invoice, editor, "total_amount", str(data.getTotalAmount()), str(request.totalAmount()));

        data.setVendorName(trimOrNull(request.vendorName()));
        data.setVendorNormalized(VendorNormalizer.normalize(data.getVendorName()));
        data.setInvoiceNumber(trimOrNull(request.invoiceNumber()));
        data.setInvoiceDate(request.invoiceDate());
        data.setDueDate(request.dueDate());
        data.setCurrency(request.currency());
        data.setSubtotal(request.subtotal());
        data.setTaxAmount(request.taxAmount());
        data.setTotalAmount(request.totalAmount());
        data.setUserCorrected(true);

        List<LineItem> existingItems = lineItemRepository.findAllByInvoiceIdOrderByLineNoAsc(invoiceId);
        List<LineItem> updatedItems;
        if (request.lineItems() != null) {
            Map<Integer, LineItem> existingByLineNo = existingItems.stream()
                .collect(Collectors.toMap(LineItem::getLineNo, Function.identity(), (a, b) -> a));

            lineItemRepository.deleteAllByInvoiceId(invoiceId);
            lineItemRepository.flush();

            updatedItems = new ArrayList<>();
            Map<String, java.math.BigDecimal> spendByCategoryId = new HashMap<>();
            int nextLineNo = 1;
            for (CorrectionRequest.CorrectionLineItem reqItem : request.lineItems()) {
                int lineNo = reqItem.lineNo() != null && reqItem.lineNo() > 0 ? reqItem.lineNo() : nextLineNo;
                nextLineNo = Math.max(nextLineNo + 1, lineNo + 1);

                LineItem prev = existingByLineNo.get(lineNo);
                Category newCategory = null;
                if (reqItem.categoryId() != null && !reqItem.categoryId().isBlank()) {
                    newCategory = categoryRepository.findById(reqItem.categoryId())
                        .orElseThrow(() -> new ApiException(HttpStatus.BAD_REQUEST, "INVALID_CATEGORY", "Category not found."));
                    boolean unchangedInactive = prev != null && prev.getCategory() != null
                        && prev.getCategory().getId().equals(newCategory.getId());
                    if (!newCategory.isActive() && !unchangedInactive) {
                        throw new ApiException(HttpStatus.BAD_REQUEST, "INACTIVE_CATEGORY", "Selected category is inactive.");
                    }
                }

                String oldCatName = (prev != null && prev.getCategory() != null) ? prev.getCategory().getName() : null;
                String newCatName = newCategory != null ? newCategory.getName() : null;
                recordCorrectionIfChanged(corrections, invoice, editor, "line_" + lineNo + ".category", oldCatName, newCatName);
                if (prev != null) {
                    recordCorrectionIfChanged(corrections, invoice, editor, "line_" + lineNo + ".description",
                        prev.getDescription(), reqItem.description());
                    recordCorrectionIfChanged(corrections, invoice, editor, "line_" + lineNo + ".line_total",
                        str(prev.getLineTotal()), str(reqItem.lineTotal()));
                }

                LineItem item = new LineItem();
                item.setInvoice(invoice);
                item.setLineNo(lineNo);
                item.setDescription(reqItem.description().trim());
                item.setQuantity(reqItem.quantity());
                item.setUnitPrice(reqItem.unitPrice());
                item.setLineTotal(reqItem.lineTotal());
                item.setCategory(newCategory);
                if (newCategory != null) {
                    item.setCategoryConfidence(java.math.BigDecimal.ONE);
                    java.math.BigDecimal weight = reqItem.lineTotal() != null
                        ? reqItem.lineTotal().abs()
                        : java.math.BigDecimal.ONE;
                    spendByCategoryId.merge(newCategory.getId(), weight, java.math.BigDecimal::add);
                }
                updatedItems.add(lineItemRepository.save(item));
            }

            if (!spendByCategoryId.isEmpty()) {
                String topCatId = spendByCategoryId.entrySet().stream()
                    .max(Map.Entry.comparingByValue())
                    .map(Map.Entry::getKey)
                    .orElse(null);
                if (topCatId != null) {
                    data.setCategory(categoryRepository.findById(topCatId).orElse(null));
                }
            } else {
                data.setCategory(null);
            }
        } else {
            updatedItems = existingItems;
        }

        invoiceDataRepository.save(data);
        if (!corrections.isEmpty()) {
            correctionRepository.saveAll(corrections);
        }

        List<ValidationResult> existingValidations = validationResultRepository.findAllByInvoiceIdOrderBySeverityAsc(invoiceId);
        List<ValidationResult> llmFindings = existingValidations.stream()
            .filter(r -> "LLM_CONSISTENCY".equals(r.getRuleCode()))
            .map(r -> {
                ValidationResult copy = new ValidationResult();
                copy.setInvoice(invoice);
                copy.setRuleCode(r.getRuleCode());
                copy.setSeverity(r.getSeverity());
                copy.setPassed(r.isPassed());
                copy.setMessage(r.getMessage());
                return copy;
            })
            .toList();

        List<ValidationResult> refreshed = new ArrayList<>(validationService.evaluateDeterministicRules(invoice, data, updatedItems));
        refreshed.addAll(llmFindings);
        validationResultRepository.deleteAllByInvoiceId(invoiceId);
        validationResultRepository.flush();
        validationResultRepository.saveAll(refreshed);

        if (invoice.getStatus() == InvoiceStatus.FAILED) {
            invoice.setStatus(InvoiceStatus.NEEDS_REVIEW);
            invoice.setStatusReason(null);
        }
        entityManager.lock(invoice, LockModeType.OPTIMISTIC_FORCE_INCREMENT);
        invoiceRepository.saveAndFlush(invoice);

        auditService.record(
            AuditActorType.USER,
            currentUser.id(),
            "INVOICE_EDITED",
            "invoice",
            invoiceId,
            Map.of("correctionCount", corrections.size()),
            ipAddress
        );

        return getInvoiceDetail(invoiceId, currentUser);
    }

    @Transactional
    public InvoiceDetailDto approveInvoice(String invoiceId, AuthenticatedUser currentUser, String ipAddress) {
        Invoice invoice = invoiceRepository.findById(invoiceId)
            .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Invoice not found."));

        if (currentUser.role() == UserRole.REVIEWER && invoice.getUploadedBy().getId().equals(currentUser.id())) {
            throw new ApiException(
                HttpStatus.FORBIDDEN,
                "SELF_APPROVAL_FORBIDDEN",
                "You cannot approve your own upload."
            );
        }

        if (invoice.getStatus() == InvoiceStatus.PROCESSING
            || invoice.getStatus() == InvoiceStatus.APPROVED
            || invoice.getStatus() == InvoiceStatus.REJECTED
            || invoice.getStatus() == InvoiceStatus.AUTO_APPROVED) {
            throw new ApiException(
                HttpStatus.CONFLICT,
                "INVALID_STATUS",
                "Invoice cannot be approved in status " + invoice.getStatus().name() + "."
            );
        }

        List<ValidationResult> results = validationResultRepository.findAllByInvoiceIdOrderBySeverityAsc(invoiceId);
        if (ValidationService.hasBlockingFailure(results)) {
            throw new ApiException(
                HttpStatus.UNPROCESSABLE_ENTITY,
                "BLOCKING_VALIDATION_FAILED",
                "Blocking validation failures remain."
            );
        }

        User reviewer = userRepository.findById(currentUser.id())
            .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "UNAUTHORIZED", "Authentication is required."));

        invoice.setStatus(InvoiceStatus.APPROVED);
        invoice.setStatusReason(null);
        invoice.setReviewedBy(reviewer);
        invoice.setReviewedAt(Instant.now());
        invoiceRepository.saveAndFlush(invoice);

        auditService.record(
            AuditActorType.USER,
            currentUser.id(),
            "INVOICE_APPROVED",
            "invoice",
            invoiceId,
            null,
            ipAddress
        );

        return getInvoiceDetail(invoiceId, currentUser);
    }

    @Transactional
    public InvoiceDetailDto rejectInvoice(
        String invoiceId,
        RejectRequest request,
        AuthenticatedUser currentUser,
        String ipAddress
    ) {
        Invoice invoice = invoiceRepository.findById(invoiceId)
            .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Invoice not found."));

        if (invoice.getStatus() == InvoiceStatus.PROCESSING
            || invoice.getStatus() == InvoiceStatus.APPROVED
            || invoice.getStatus() == InvoiceStatus.REJECTED) {
            throw new ApiException(
                HttpStatus.CONFLICT,
                "INVALID_STATUS",
                "Invoice cannot be rejected in status " + invoice.getStatus().name() + "."
            );
        }

        User reviewer = userRepository.findById(currentUser.id())
            .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "UNAUTHORIZED", "Authentication is required."));

        invoice.setStatus(InvoiceStatus.REJECTED);
        invoice.setStatusReason(request.reason().trim());
        invoice.setReviewedBy(reviewer);
        invoice.setReviewedAt(Instant.now());
        invoiceRepository.saveAndFlush(invoice);

        auditService.record(
            AuditActorType.USER,
            currentUser.id(),
            "INVOICE_REJECTED",
            "invoice",
            invoiceId,
            null,
            ipAddress
        );

        return getInvoiceDetail(invoiceId, currentUser);
    }

    @Transactional
    public void reprocessInvoice(String invoiceId, AuthenticatedUser currentUser, String ipAddress) {
        Invoice invoice = invoiceRepository.findById(invoiceId)
            .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Invoice not found."));

        if (invoice.getStatus() != InvoiceStatus.FAILED && invoice.getStatus() != InvoiceStatus.NEEDS_REVIEW) {
            throw new ApiException(
                HttpStatus.CONFLICT,
                "INVALID_STATUS",
                "Only FAILED or NEEDS_REVIEW invoices can be reprocessed."
            );
        }

        invoice.setStatus(InvoiceStatus.PROCESSING);
        invoice.setStatusReason(null);
        invoiceRepository.saveAndFlush(invoice);

        auditService.record(
            AuditActorType.USER,
            currentUser.id(),
            "INVOICE_REPROCESS_REQUESTED",
            "invoice",
            invoiceId,
            null,
            ipAddress
        );

        String traceId = MDC.get(RequestIdFilter.TRACE_ID_KEY);
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                processingService.processInvoiceAsync(invoiceId, traceId);
            }
        });
    }

    private static void recordCorrectionIfChanged(
        List<Correction> corrections,
        Invoice invoice,
        User editor,
        String fieldName,
        String oldValue,
        String newValue
    ) {
        String normalizedOld = trimOrNull(oldValue);
        String normalizedNew = trimOrNull(newValue);
        if (!Objects.equals(normalizedOld, normalizedNew)) {
            Correction c = new Correction();
            c.setInvoice(invoice);
            c.setFieldName(truncate(fieldName, 60));
            c.setOldValue(truncate(normalizedOld, 500));
            c.setNewValue(truncate(normalizedNew, 500));
            c.setCorrectedBy(editor);
            corrections.add(c);
        }
    }

    private static String trimOrNull(String val) {
        if (val == null) {
            return null;
        }
        String t = val.trim();
        return t.isEmpty() ? null : t;
    }

    private static String str(Object val) {
        return val == null ? null : val.toString();
    }

    private static String truncate(String val, int maxLen) {
        if (val == null) {
            return null;
        }
        return val.length() <= maxLen ? val : val.substring(0, maxLen);
    }

    @Transactional
    public void deleteInvoice(String invoiceId, AuthenticatedUser currentUser, String ipAddress) {
        Invoice invoice = invoiceRepository.findById(invoiceId)
            .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Invoice not found."));
        String storedFilename = invoice.getStoredFilename();
        invoiceRepository.delete(invoice);
        invoiceRepository.flush();
        fileStorageService.deleteIfExists(storedFilename);

        auditService.record(
            AuditActorType.USER,
            currentUser.id(),
            "INVOICE_DELETED",
            "invoice",
            invoiceId,
            null,
            ipAddress
        );
    }

    private Invoice findAuthorizedInvoice(String invoiceId, AuthenticatedUser currentUser) {
        if (currentUser.role() == UserRole.USER) {
            return invoiceRepository.findByIdAndUploadedById(invoiceId, currentUser.id())
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Invoice not found."));
        }
        return invoiceRepository.findById(invoiceId)
            .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Invoice not found."));
    }

    private InvoiceSummaryDto toSummary(Invoice invoice, InvoiceData data, long blockingIssuesCount) {
        return new InvoiceSummaryDto(
            invoice.getId(),
            invoice.getStatus(),
            data != null ? data.getVendorName() : null,
            data != null ? data.getInvoiceNumber() : null,
            data != null ? data.getInvoiceDate() : null,
            data != null ? data.getTotalAmount() : null,
            data != null ? data.getCurrency() : null,
            (data != null && data.getCategory() != null) ? data.getCategory().getName() : null,
            invoice.getOverallConfidence(),
            invoice.getUploadedBy().getFullName(),
            invoice.getCreatedAt(),
            blockingIssuesCount
        );
    }
}
