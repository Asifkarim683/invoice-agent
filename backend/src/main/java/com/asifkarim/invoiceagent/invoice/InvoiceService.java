package com.asifkarim.invoiceagent.invoice;

import com.asifkarim.invoiceagent.audit.AuditActorType;
import com.asifkarim.invoiceagent.audit.AuditService;
import com.asifkarim.invoiceagent.auth.AuthenticatedUser;
import com.asifkarim.invoiceagent.common.ApiException;
import com.asifkarim.invoiceagent.common.RequestIdFilter;
import com.asifkarim.invoiceagent.config.AppStorageProperties;
import com.asifkarim.invoiceagent.user.User;
import com.asifkarim.invoiceagent.user.UserRepository;
import com.asifkarim.invoiceagent.user.UserRole;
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

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class InvoiceService {

    private final InvoiceRepository invoiceRepository;
    private final InvoiceDataRepository invoiceDataRepository;
    private final LineItemRepository lineItemRepository;
    private final ValidationResultRepository validationResultRepository;
    private final UserRepository userRepository;
    private final FileStorageService fileStorageService;
    private final InvoiceProcessingService processingService;
    private final AuditService auditService;
    private final AppStorageProperties storageProperties;

    public InvoiceService(
        InvoiceRepository invoiceRepository,
        InvoiceDataRepository invoiceDataRepository,
        LineItemRepository lineItemRepository,
        ValidationResultRepository validationResultRepository,
        UserRepository userRepository,
        FileStorageService fileStorageService,
        InvoiceProcessingService processingService,
        AuditService auditService,
        AppStorageProperties storageProperties
    ) {
        this.invoiceRepository = invoiceRepository;
        this.invoiceDataRepository = invoiceDataRepository;
        this.lineItemRepository = lineItemRepository;
        this.validationResultRepository = validationResultRepository;
        this.userRepository = userRepository;
        this.fileStorageService = fileStorageService;
        this.processingService = processingService;
        this.auditService = auditService;
        this.storageProperties = storageProperties;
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
        LocalDate to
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

        Page<Invoice> pageResult = invoiceRepository.findAll(
            spec,
            PageRequest.of(safePage, safeSize, Sort.by(Sort.Direction.DESC, "createdAt"))
        );

        List<String> ids = pageResult.getContent().stream().map(Invoice::getId).toList();
        Map<String, InvoiceData> dataByInvoiceId = ids.isEmpty()
            ? Map.of()
            : invoiceDataRepository.findAllById(ids).stream()
                .collect(Collectors.toMap(InvoiceData::getInvoiceId, Function.identity()));

        List<InvoiceSummaryDto> content = pageResult.getContent().stream()
            .map(inv -> toSummary(inv, dataByInvoiceId.get(inv.getId())))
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
            invoice.getVersion()
        );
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

    private InvoiceSummaryDto toSummary(Invoice invoice, InvoiceData data) {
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
            invoice.getCreatedAt()
        );
    }
}
