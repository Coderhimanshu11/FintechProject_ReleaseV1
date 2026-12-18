package org.example.fintech.dto.request;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.example.fintech.model.enums.AccountType;

/** Payload for {@code POST /api/v1/accounts}: which kind of account to open. */
public record CreateAccountRequest(
        @NotNull AccountType accountType,

        @Pattern(regexp = "^[A-Z]{3}$", message = "Currency must be a 3-letter ISO code")
        String currency,

        @Size(max = 50) String nickname
) {
    public String currencyOrDefault(String fallback) {
        return currency == null || currency.isBlank() ? fallback : currency;
    }
}
