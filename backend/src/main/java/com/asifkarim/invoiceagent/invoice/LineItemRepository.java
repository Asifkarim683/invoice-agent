package com.asifkarim.invoiceagent.invoice;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface LineItemRepository extends JpaRepository<LineItem, String> {

    List<LineItem> findAllByInvoiceIdOrderByLineNoAsc(String invoiceId);

    void deleteAllByInvoiceId(String invoiceId);
}
