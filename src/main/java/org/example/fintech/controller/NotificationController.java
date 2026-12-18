package org.example.fintech.controller;

import lombok.RequiredArgsConstructor;
import org.example.fintech.dto.response.NotificationResponse;
import org.example.fintech.service.NotificationService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import java.security.Principal;
import java.util.List;

@RestController
@RequestMapping("/api/v1/notifications")
@RequiredArgsConstructor
public class NotificationController {

    private final NotificationService notificationService;

    @GetMapping
    public List<NotificationResponse> inbox(Principal principal) {
        return notificationService.inbox(principal.getName());
    }

    @PostMapping("/{id}/read")
    public NotificationResponse markRead(Principal principal, @PathVariable Long id) {
        return notificationService.markRead(principal.getName(), id);
    }
}
