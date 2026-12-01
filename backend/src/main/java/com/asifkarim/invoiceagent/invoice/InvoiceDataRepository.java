package com.asifkarim.invoiceagent.invoice;

import org.springframework.data.jpa.repository.JpaRepository;

import java.math.BigDecimal;
import java.util.List;

public interface InvoiceDataRepository extends JpaRepository<InvoiceData, String> {

    boolean existsByVendorNormalizedAndInvoiceNumberAndTotalAmountAndInvoiceIdNot(
        String vendorNormalized,
        String invoiceNumber,
        BigDecimal totalAmount,
        String excludeInvoiceId
    );

    List<InvoiceData> findAllByVendorNormalizedAndInvoiceIdNot(String vendorNormalized, String excludeInvoiceId);
}
