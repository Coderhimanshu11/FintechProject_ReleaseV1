package org.example.fintech.dto.response;

import org.example.fintech.model.Account;
import org.example.fintech.model.enums.AccountStatus;
import org.example.fintech.model.enums.AccountType;
import java.math.BigDecimal;
import java.time.LocalDateTime;

public record AccountResponse(
        String accountNumber,
        AccountType accountType,
        String nickname,
        String currency,
        BigDecimal balance,
        AccountStatus status,
        LocalDateTime createdAt
) {
    public static AccountResponse from(Account account) {
        return new AccountResponse(
                account.getAccountNumber(),
                account.getAccountType(),
                account.getNickname(),
                account.getCurrency(),
                account.getBalance(),
                account.getStatus(),
                account.getCreatedAt());
    }
}
