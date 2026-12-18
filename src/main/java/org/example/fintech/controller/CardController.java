package org.example.fintech.controller;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.example.fintech.dto.request.CardIssueRequest;
import org.example.fintech.dto.response.CardIssueResponse;
import org.example.fintech.dto.response.CardResponse;
import org.example.fintech.model.enums.CardStatus;
import org.example.fintech.service.CardService;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import java.security.Principal;
import java.util.List;

@RestController
@RequestMapping("/api/v1/cards")
@RequiredArgsConstructor
public class CardController {

    private final CardService cardService;

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public CardIssueResponse issue(Principal principal,
                                   @Valid @RequestBody(required = false) CardIssueRequest request) {
        return cardService.issue(principal.getName(), request != null ? request : CardIssueRequest.defaults());
    }

    @GetMapping
    public List<CardResponse> myCards(Principal principal) {
        return cardService.myCards(principal.getName());
    }

    @PostMapping("/{id}/freeze")
    public CardResponse freeze(Principal principal, @PathVariable Long id) {
        return cardService.changeStatus(principal.getName(), id, CardStatus.FROZEN);
    }

    @PostMapping("/{id}/unfreeze")
    public CardResponse unfreeze(Principal principal, @PathVariable Long id) {
        return cardService.changeStatus(principal.getName(), id, CardStatus.ACTIVE);
    }

    @PostMapping("/{id}/cancel")
    public CardResponse cancel(Principal principal, @PathVariable Long id) {
        return cardService.changeStatus(principal.getName(), id, CardStatus.CANCELLED);
    }
}
