package org.example.fintech.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import org.example.fintech.model.Notification;

public interface NotificationRepository extends JpaRepository<Notification, Long> {

    List<Notification> findByUserIdOrderByCreatedAtDesc(Long userId);
}
