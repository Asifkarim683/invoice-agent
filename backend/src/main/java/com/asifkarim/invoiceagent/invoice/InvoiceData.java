package com.asifkarim.invoiceagent.invoice;

import com.asifkarim.invoiceagent.category.Category;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToOne;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PostPersist;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import org.springframework.data.domain.Persistable;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Map;

@Entity
@Table(name = "invoice_data")
public class InvoiceData implements Persistable<String> {

    @Id
    @Column(name = "invoice_id", nullable = false, length = 36, columnDefinition = "CHAR(36)")
    private String invoiceId;

    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "invoice_id", insertable = false, updatable = false)
    private Invoice invoice;

    @Transient
    private boolean isNew = true;

    @Column(name = "vendor_name", length = 255)
    private String vendorName;

    @Column(name = "vendor_normalized", length = 255)
    private String vendorNormalized;

    @Column(name = "invoice_number", length = 100)
    private String invoiceNumber;

    @Column(name = "invoice_date")
    private LocalDate invoiceDate;

    @Column(name = "due_date")
    private LocalDate dueDate;

    @Column(length = 3, columnDefinition = "CHAR(3)")
    private String currency;

    @Column(precision = 14, scale = 2)
    private BigDecimal subtotal;

    @Column(name = "tax_amount", precision = 14, scale = 2)
    private BigDecimal taxAmount;

    @Column(name = "total_amount", precision = 14, scale = 2)
    private BigDecimal totalAmount;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "category_id", columnDefinition = "CHAR(36)")
    private Category category;

    @Column(name = "extraction_confidence", precision = 4, scale = 3)
    private BigDecimal extractionConfidence;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "field_confidence", columnDefinition = "JSON")
    private Map<String, BigDecimal> fieldConfidence;

    @Column(name = "is_user_corrected", nullable = false)
    private boolean isUserCorrected = false;

    @Column(name = "updated_at", nullable = false, columnDefinition = "DATETIME(3)")
    private Instant updatedAt;

    @PrePersist
    @PreUpdate
    void onSave() {
        updatedAt = Instant.now();
    }

    @PostLoad
    @PostPersist
    void markNotNew() {
        isNew = false;
    }

    @Override
    public String getId() {
        return invoiceId;
    }

    @Override
    public boolean isNew() {
        return isNew;
    }

    public String getInvoiceId() {
        return invoiceId;
    }

    public void setInvoiceId(String invoiceId) {
        this.invoiceId = invoiceId;
    }

    public Invoice getInvoice() {
        return invoice;
    }

    public void setInvoice(Invoice invoice) {
        this.invoice = invoice;
        this.invoiceId = invoice == null ? null : invoice.getId();
    }

    public String getVendorName() {
        return vendorName;
    }

    public void setVendorName(String vendorName) {
        this.vendorName = vendorName;
    }

    public String getVendorNormalized() {
        return vendorNormalized;
    }

    public void setVendorNormalized(String vendorNormalized) {
        this.vendorNormalized = vendorNormalized;
    }

    public String getInvoiceNumber() {
        return invoiceNumber;
    }

    public void setInvoiceNumber(String invoiceNumber) {
        this.invoiceNumber = invoiceNumber;
    }

    public LocalDate getInvoiceDate() {
        return invoiceDate;
    }

    public void setInvoiceDate(LocalDate invoiceDate) {
        this.invoiceDate = invoiceDate;
    }

    public LocalDate getDueDate() {
        return dueDate;
    }

    public void setDueDate(LocalDate dueDate) {
        this.dueDate = dueDate;
    }

    public String getCurrency() {
        return currency;
    }

    public void setCurrency(String currency) {
        this.currency = currency;
    }

    public BigDecimal getSubtotal() {
        return subtotal;
    }

    public void setSubtotal(BigDecimal subtotal) {
        this.subtotal = subtotal;
    }

    public BigDecimal getTaxAmount() {
        return taxAmount;
    }

    public void setTaxAmount(BigDecimal taxAmount) {
        this.taxAmount = taxAmount;
    }

    public BigDecimal getTotalAmount() {
        return totalAmount;
    }

    public void setTotalAmount(BigDecimal totalAmount) {
        this.totalAmount = totalAmount;
    }

    public Category getCategory() {
        return category;
    }

    public void setCategory(Category category) {
        this.category = category;
    }

    public BigDecimal getExtractionConfidence() {
        return extractionConfidence;
    }

    public void setExtractionConfidence(BigDecimal extractionConfidence) {
        this.extractionConfidence = extractionConfidence;
    }

    public Map<String, BigDecimal> getFieldConfidence() {
        return fieldConfidence;
    }

    public void setFieldConfidence(Map<String, BigDecimal> fieldConfidence) {
        this.fieldConfidence = fieldConfidence;
    }

    public boolean isUserCorrected() {
        return isUserCorrected;
    }

    public void setUserCorrected(boolean userCorrected) {
        isUserCorrected = userCorrected;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
