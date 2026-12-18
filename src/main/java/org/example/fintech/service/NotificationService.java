package org.example.fintech.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.example.fintech.dto.response.NotificationResponse;
import org.example.fintech.exception.ApiException;
import org.example.fintech.model.Notification;
import org.example.fintech.model.User;
import org.example.fintech.model.enums.NotificationType;
import org.example.fintech.repository.NotificationRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.List;

/** In-app inbox. Notifications are created by event consumers and read by their owner. */
@Slf4j
@Service
@RequiredArgsConstructor
public class NotificationService {

    private final NotificationRepository notificationRepository;
    private final UserService userService;

    @Transactional(readOnly = true)
    public List<NotificationResponse> inbox(String username) {
        User user = userService.requireByUsername(username);
        return notificationRepository.findByUserIdOrderByCreatedAtDesc(user.getId()).stream()
                .map(NotificationResponse::from)
                .toList();
    }

    @Transactional
    public NotificationResponse markRead(String username, Long notificationId) {
        User user = userService.requireByUsername(username);
        Notification notification = notificationRepository.findById(notificationId)
                .orElseThrow(() -> ApiException.notFound("Notification not found"));
        if (!notification.getUserId().equals(user.getId())) {
            log.warn("cross-user notification access denied user={} notification={}", username, notificationId);
            throw ApiException.forbidden("Not your notification");
        }
        if (!notification.isRead()) {
            notification.setRead(true);
            log.debug("notification read user={} notification={}", username, notificationId);
        }
        return NotificationResponse.from(notification);
    }

    /** Used by event consumers; not exposed over HTTP. */
    @Transactional
    public Notification deliver(Long userId, NotificationType type, String title, String message) {
        Notification saved = notificationRepository.save(Notification.builder()
                .userId(userId)
                .type(type)
                .title(title)
                .message(message)
                .build());
        log.info("notification delivered userId={} type={} notification={}", userId, type, saved.getId());
        return saved;
    }
}
