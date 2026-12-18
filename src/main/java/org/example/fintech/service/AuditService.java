package org.example.fintech.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.example.fintech.dto.response.AuditLogResponse;
import org.example.fintech.logging.MdcKeys;
import org.example.fintech.model.AuditLog;
import org.example.fintech.model.enums.AuditAction;
import org.example.fintech.repository.AuditLogRepository;
import org.slf4j.MDC;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.List;

/**
 * Append-only audit trail. Every record captures the current request id so an
 * audit row can be joined back to the application log for the same request.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AuditService {

    private final AuditLogRepository auditLogRepository;

    public void record(String actor, AuditAction action, String details) {
        String requestId = MDC.get(MdcKeys.REQUEST_ID);
        auditLogRepository.save(AuditLog.builder()
                .actor(actor)
                .action(action)
                .details(details)
                .requestId(requestId)
                .build());
        log.info("audit actor={} action={} details={}", actor, action, details);
    }

    @Transactional(readOnly = true)
    public List<AuditLogResponse> latest() {
        return auditLogRepository.findTop100ByOrderByCreatedAtDesc().stream()
                .map(AuditLogResponse::from)
                .toList();
    }
}
