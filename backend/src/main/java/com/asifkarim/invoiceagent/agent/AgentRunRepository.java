package com.asifkarim.invoiceagent.agent;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface AgentRunRepository extends JpaRepository<AgentRun, String> {

    List<AgentRun> findAllByInvoiceIdOrderByCreatedAtAsc(String invoiceId);
}
