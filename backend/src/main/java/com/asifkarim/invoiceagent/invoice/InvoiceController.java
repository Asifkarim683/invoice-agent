package com.asifkarim.invoiceagent.invoice;

import com.asifkarim.invoiceagent.audit.AuditService;
import com.asifkarim.invoiceagent.auth.AuthenticatedUser;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.core.io.Resource;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;

@RestController
@RequestMapping("/api/v1/invoices")
public class InvoiceController {

    private final InvoiceService invoiceService;

    public InvoiceController(InvoiceService invoiceService) {
        this.invoiceService = invoiceService;
    }

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<List<UploadResultDto>> uploadInvoices(
        @RequestParam("files") List<MultipartFile> files,
        @AuthenticationPrincipal AuthenticatedUser currentUser,
        HttpServletRequest request
    ) {
        List<UploadResultDto> results = invoiceService.uploadBatch(files, currentUser, AuditService.extractIp(request));
        return ResponseEntity.status(HttpStatus.MULTI_STATUS).body(results);
    }

    @GetMapping
    public InvoicePageDto listInvoices(
        @AuthenticationPrincipal AuthenticatedUser currentUser,
        @RequestParam(defaultValue = "0") int page,
        @RequestParam(defaultValue = "20") int size,
        @RequestParam(required = false) InvoiceStatus status,
        @RequestParam(required = false) String q,
        @RequestParam(required = false) String categoryId,
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
        @RequestParam(defaultValue = "desc") String sort
    ) {
        return invoiceService.listInvoices(currentUser, page, size, status, q, categoryId, from, to, sort);
    }

    @GetMapping("/{id}")
    public InvoiceDetailDto getInvoice(
        @PathVariable String id,
        @AuthenticationPrincipal AuthenticatedUser currentUser
    ) {
        return invoiceService.getInvoiceDetail(id, currentUser);
    }

    @GetMapping("/{id}/history")
    public List<InvoiceHistoryItemDto> getInvoiceHistory(
        @PathVariable String id,
        @AuthenticationPrincipal AuthenticatedUser currentUser
    ) {
        return invoiceService.getInvoiceHistory(id, currentUser);
    }

    @GetMapping("/{id}/file")
    public ResponseEntity<Resource> getInvoiceFile(
        @PathVariable String id,
        @AuthenticationPrincipal AuthenticatedUser currentUser
    ) {
        InvoiceService.LoadedInvoiceFile loaded = invoiceService.loadInvoiceFile(id, currentUser);
        ContentDisposition disposition = ContentDisposition.inline()
            .filename(loaded.originalFilename(), StandardCharsets.UTF_8)
            .build();

        return ResponseEntity.ok()
            .contentType(MediaType.parseMediaType(loaded.mimeType()))
            .header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
            .header(HttpHeaders.CACHE_CONTROL, "private, no-store")
            .header("X-Content-Type-Options", "nosniff")
            .body(loaded.resource());
    }

    @PatchMapping("/{id}/data")
    @PreAuthorize("hasAnyRole('REVIEWER', 'ADMIN')")
    public InvoiceDetailDto updateInvoiceData(
        @PathVariable String id,
        @Valid @RequestBody CorrectionRequest request,
        @AuthenticationPrincipal AuthenticatedUser currentUser,
        HttpServletRequest servletRequest
    ) {
        return invoiceService.updateInvoiceData(id, request, currentUser, AuditService.extractIp(servletRequest));
    }

    @PostMapping("/{id}/approve")
    @PreAuthorize("hasAnyRole('REVIEWER', 'ADMIN')")
    public InvoiceDetailDto approveInvoice(
        @PathVariable String id,
        @AuthenticationPrincipal AuthenticatedUser currentUser,
        HttpServletRequest servletRequest
    ) {
        return invoiceService.approveInvoice(id, currentUser, AuditService.extractIp(servletRequest));
    }

    @PostMapping("/{id}/reject")
    @PreAuthorize("hasAnyRole('REVIEWER', 'ADMIN')")
    public InvoiceDetailDto rejectInvoice(
        @PathVariable String id,
        @Valid @RequestBody RejectRequest request,
        @AuthenticationPrincipal AuthenticatedUser currentUser,
        HttpServletRequest servletRequest
    ) {
        return invoiceService.rejectInvoice(id, request, currentUser, AuditService.extractIp(servletRequest));
    }

    @PostMapping("/{id}/reprocess")
    @PreAuthorize("hasAnyRole('REVIEWER', 'ADMIN')")
    public ResponseEntity<Void> reprocessInvoice(
        @PathVariable String id,
        @AuthenticationPrincipal AuthenticatedUser currentUser,
        HttpServletRequest servletRequest
    ) {
        invoiceService.reprocessInvoice(id, currentUser, AuditService.extractIp(servletRequest));
        return ResponseEntity.accepted().build();
    }

    @DeleteMapping("/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<Void> deleteInvoice(
        @PathVariable String id,
        @AuthenticationPrincipal AuthenticatedUser currentUser,
        HttpServletRequest request
    ) {
        invoiceService.deleteInvoice(id, currentUser, AuditService.extractIp(request));
        return ResponseEntity.noContent().build();
    }
}
