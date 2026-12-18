package org.example.fintech.dto.response;

import java.time.LocalDateTime;
import org.example.fintech.model.Card;
import org.example.fintech.model.enums.CardStatus;
import org.example.fintech.model.enums.CardType;

public record CardResponse(
        Long id,
        String maskedNumber,
        String cardHolder,
        int expiryMonth,
        int expiryYear,
        CardType cardType,
        CardStatus status,
        String linkedAccountNumber,
        LocalDateTime createdAt
) {
    public static CardResponse from(Card card) {
        return new CardResponse(
                card.getId(),
                card.getMaskedNumber(),
                card.getCardHolder(),
                card.getExpiryMonth(),
                card.getExpiryYear(),
                card.getCardType(),
                card.getStatus(),
                card.getAccount().getAccountNumber(),
                card.getCreatedAt());
    }
}
