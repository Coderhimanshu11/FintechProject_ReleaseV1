package org.example.fintech.controller;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import java.security.Principal;
import org.example.fintech.dto.request.ChatRequest;
import org.example.fintech.dto.response.ChatResponse;
import org.example.fintech.service.AiChatService;

@RestController
@RequestMapping("/api/v1/ai")
@RequiredArgsConstructor
public class AiChatController {

    private final AiChatService aiChatService;

    @PostMapping("/chat")
    public ChatResponse chat(Principal principal, @Valid @RequestBody ChatRequest request) {
        return aiChatService.chat(principal.getName(), request.message(), request.history());
    }
}
