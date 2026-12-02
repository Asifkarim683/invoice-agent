package com.asifkarim.invoiceagent.audit;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * Append-only repository for audit_log (exposes read and insert operations only).
 */
public interface AuditLogRepository extends Repository<AuditLog, Long> {

    AuditLog save(AuditLog entry);

    Optional<AuditLog> findById(Long id);

    Page<AuditLog> findAll(Pageable pageable);

    List<AuditLog> findAllByEntityTypeAndEntityIdOrderByCreatedAtDesc(String entityType, String entityId);

    @Query("""
        SELECT a FROM AuditLog a
        WHERE (:actorType IS NULL OR a.actorType = :actorType)
          AND (:actionPattern IS NULL OR LOWER(a.action) LIKE :actionPattern)
          AND (:fromTs IS NULL OR a.createdAt >= :fromTs)
          AND (:toTs IS NULL OR a.createdAt < :toTs)
        """)
    Page<AuditLog> search(
        @Param("actorType") AuditActorType actorType,
        @Param("actionPattern") String actionPattern,
        @Param("fromTs") Instant fromTs,
        @Param("toTs") Instant toTs,
        Pageable pageable
    );
}
