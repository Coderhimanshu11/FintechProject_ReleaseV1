package org.example.fintech.dto.response;

import org.example.fintech.model.AuditLog;
import org.example.fintech.model.enums.AuditAction;
import java.time.LocalDateTime;

public record AuditLogResponse(
        Long id,
        String actor,
        AuditAction action,
        String details,
        String requestId,
        LocalDateTime createdAt
) {
    public static AuditLogResponse from(AuditLog log) {
        return new AuditLogResponse(log.getId(), log.getActor(), log.getAction(),
                log.getDetails(), log.getRequestId(), log.getCreatedAt());
    }
}
