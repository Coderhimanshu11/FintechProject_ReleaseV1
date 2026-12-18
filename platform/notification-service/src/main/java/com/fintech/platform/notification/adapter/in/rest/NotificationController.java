package com.fintech.platform.notification.adapter.in.rest;

import com.fintech.platform.notification.application.port.in.NotificationView;
import com.fintech.platform.notification.application.port.out.NotificationStorePort;
import com.fintech.platform.notification.application.port.out.NotificationStorePort.RecipientPreference;
import com.fintech.platform.notification.domain.model.NotificationCategory;
import com.fintech.platform.notification.domain.model.NotificationChannel;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.time.Clock;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;

/**
 * The in-app inbox and preference management.
 *
 * <p>There is deliberately <strong>no send endpoint</strong>. Notifications are
 * consequences of domain events, not requests; an HTTP send would immediately become the
 * best-known way to bypass preferences, quiet hours, and rate limits.
 */
@RestController
@RequestMapping("/v1")
class NotificationController {

    private final NotificationStorePort store;
    private final Clock clock;

    NotificationController(NotificationStorePort store, Clock clock) {
        this.store = store;
        this.clock = clock;
    }

    @GetMapping("/notifications")
    List<NotificationResponse> inbox(@RequestParam UUID recipientId,
                                     @RequestParam(defaultValue = "50") @Min(1) @Max(200) int limit) {
        return store.inbox(recipientId, limit).stream().map(NotificationResponse::from).toList();
    }

    @PostMapping("/notifications/{id}/read")
    void markRead(@PathVariable UUID id, @RequestParam UUID recipientId) {
        // Ownership is part of the update predicate, not a check afterwards: another
        // customer's id simply matches no row.
        store.markRead(id, recipientId, clock.instant());
    }

    @PutMapping("/preferences")
    void updatePreference(@Valid @RequestBody PreferenceRequest request) {
        if (!request.category().optOutAllowed() && !request.enabled()) {
            // Refused at the API as well as by a database CHECK. An attacker who has
            // taken over a session must not be able to silence the alarm that would
            // reveal them.
            throw new MandatoryCategoryException(request.category());
        }
        store.upsertPreference(new RecipientPreference(request.customerId(), request.channel(),
                request.category(), request.enabled(), request.quietHoursStart(),
                request.quietHoursEnd(),
                request.timezone() == null ? ZoneId.of("UTC") : ZoneId.of(request.timezone())));
    }

    /** Operator action: return a permanently failed notification to the queue. */
    @PostMapping("/notifications/{id}/redrive")
    @PreAuthorize("hasRole('SUPPORT') or hasAuthority('SCOPE_notification.admin')")
    void redrive(@PathVariable UUID id) {
        store.redrive(id, clock.instant());
    }

    @ExceptionHandler(MandatoryCategoryException.class)
    ProblemDetail onMandatoryCategory(MandatoryCategoryException e) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.UNPROCESSABLE_ENTITY, e.getMessage());
        problem.setType(URI.create("https://fintech.example/problems/mandatory-category"));
        problem.setTitle("This category cannot be disabled");
        return problem;
    }

    static class MandatoryCategoryException extends RuntimeException {
        MandatoryCategoryException(NotificationCategory category) {
            super(category + " notifications cannot be switched off");
        }
    }

    record PreferenceRequest(@NotNull UUID customerId, @NotNull NotificationChannel channel,
                             @NotNull NotificationCategory category, boolean enabled,
                             @Min(0) @Max(23) Integer quietHoursStart,
                             @Min(0) @Max(23) Integer quietHoursEnd, String timezone) {
    }

    /** No body and no hash: the inbox renders the subject, and the body is transient. */
    record NotificationResponse(UUID id, String channel, String category, String subject,
                                String status, boolean read, String createdAt) {

        static NotificationResponse from(NotificationView view) {
            return new NotificationResponse(view.id(), view.channel().name(),
                    view.category().name(), view.renderedSubject(), view.status().name(),
                    view.readAt() != null, view.createdAt().toString());
        }
    }
}
