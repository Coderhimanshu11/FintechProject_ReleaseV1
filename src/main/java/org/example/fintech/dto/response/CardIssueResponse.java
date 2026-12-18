package org.example.fintech.dto.response;

/**
 * Returned once at issue time — the full number and CVV are not stored and
 * cannot be retrieved again.
 */
public record CardIssueResponse(
        CardResponse card,
        String fullNumber,
        String cvv
) {
}
