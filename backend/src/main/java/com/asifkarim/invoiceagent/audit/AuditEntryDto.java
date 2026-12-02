package com.asifkarim.invoiceagent.audit;

import java.time.Instant;
import java.util.Map;

public record AuditEntryDto(
    Long id,
    AuditActorType actorType,
    String actorId,
    String action,
    String entityType,
    String entityId,
    Map<String, Object> details,
    Instant createdAt
) {
    public static AuditEntryDto from(AuditLog entry) {
        return new AuditEntryDto(
            entry.getId(),
            entry.getActorType(),
            entry.getActorId(),
            entry.getAction(),
            entry.getEntityType(),
            entry.getEntityId(),
            entry.getDetails(),
            entry.getCreatedAt()
        );
    }
}
