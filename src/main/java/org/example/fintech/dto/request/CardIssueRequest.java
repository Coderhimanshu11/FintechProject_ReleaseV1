package org.example.fintech.dto.request;

import jakarta.validation.constraints.Size;
import org.example.fintech.model.enums.CardType;

/**
 * Payload for {@code POST /api/v1/cards}. Both fields are optional: the card
 * links to the first account of the caller and defaults to a virtual debit card.
 */
public record CardIssueRequest(
        @Size(max = 20) String accountNumber,
        CardType cardType
) {
    public static CardIssueRequest defaults() {
        return new CardIssueRequest(null, null);
    }

    public CardType cardTypeOrDefault() {
        return cardType != null ? cardType : CardType.VIRTUAL_DEBIT;
    }
}
