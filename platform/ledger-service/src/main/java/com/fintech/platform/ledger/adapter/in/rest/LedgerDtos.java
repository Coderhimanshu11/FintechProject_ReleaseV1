package com.fintech.platform.ledger.adapter.in.rest;

import com.fintech.platform.ledger.application.port.in.CreateAccountUseCase.CreateAccountCommand;
import com.fintech.platform.ledger.application.port.in.LedgerQueries;
import com.fintech.platform.ledger.application.port.in.LedgerQueries.BalanceView;
import com.fintech.platform.ledger.application.port.in.LedgerQueries.StatementPage;
import com.fintech.platform.ledger.application.port.in.PostEntryUseCase.PostEntryCommand;
import com.fintech.platform.ledger.application.port.in.PostEntryUseCase.PostEntryResult;
import com.fintech.platform.ledger.application.port.in.PostEntryUseCase.PostingCommand;
import com.fintech.platform.ledger.domain.model.AccountType;
import com.fintech.platform.ledger.domain.model.Direction;
import com.fintech.platform.ledger.domain.model.LedgerAccount;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** REST contracts. Immutable records; validation at the edge. */
final class LedgerDtos {

    private LedgerDtos() {
    }

    record CreateAccountRequest(
            @NotBlank @Size(max = 64) String ownerRef,
            @NotNull AccountType type,
            @NotBlank @Size(min = 3, max = 3) String currency,
            boolean allowNegative
    ) {
        CreateAccountCommand toCommand() {
            return new CreateAccountCommand(ownerRef, type, currency.toUpperCase(), allowNegative);
        }
    }

    record AccountResponse(UUID id, String accountNumber, String ownerRef, AccountType type,
                           String currency, String status, boolean allowNegative,
                           Instant createdAt) {
        static AccountResponse from(LedgerAccount account) {
            return new AccountResponse(account.id(), account.accountNumber(), account.ownerRef(),
                    account.type(), account.currency().getCurrencyCode(),
                    account.status().name(), account.allowNegative(), account.createdAt());
        }
    }

    record PostingDto(
            @NotNull UUID accountId,
            @NotNull Direction direction,
            @Positive long amountMinor,
            @NotBlank @Size(min = 3, max = 3) String currency
    ) {
        PostingCommand toCommand() {
            return new PostingCommand(accountId, direction, amountMinor, currency.toUpperCase());
        }
    }

    record PostEntryRequest(
            @NotBlank @Size(max = 64) String entryRef,
            @Size(max = 100) String idempotencyKey,
            @NotBlank @Size(max = 32) String sourceService,
            @Size(max = 255) String description,
            @NotNull @Size(min = 2, max = 64) List<@Valid PostingDto> postings
    ) {
        PostEntryCommand toCommand() {
            return new PostEntryCommand(entryRef, idempotencyKey, sourceService, description,
                    postings.stream().map(PostingDto::toCommand).toList());
        }
    }

    record PostingResponse(UUID accountId, Direction direction, long amountMinor,
                           String currency, long resultingBalanceMinor) {
    }

    record PostEntryResponse(UUID entryId, String entryRef, Instant postedAt, boolean replay,
                             List<PostingResponse> postings) {
        static PostEntryResponse from(PostEntryResult result) {
            return new PostEntryResponse(result.entryId(), result.entryRef(), result.postedAt(),
                    result.replay(), result.postings().stream()
                    .map(o -> new PostingResponse(o.accountId(), o.direction(), o.amountMinor(),
                            o.currency(), o.resultingBalanceMinor()))
                    .toList());
        }
    }

    record BalanceResponse(UUID accountId, String accountNumber, long balanceMinor,
                           String currency, Instant updatedAt) {
        static BalanceResponse from(BalanceView view) {
            return new BalanceResponse(view.accountId(), view.accountNumber(),
                    view.balanceMinor(), view.currency(), view.updatedAt());
        }
    }

    record StatementResponse(List<StatementLineDto> lines, int page, int size,
                             long totalElements) {
        static StatementResponse from(StatementPage statementPage) {
            return new StatementResponse(statementPage.lines().stream()
                    .map(line -> new StatementLineDto(line.postingId(), line.entryRef(),
                            line.description(), line.direction(), line.amountMinor(),
                            line.currency(), line.resultingBalanceMinor(), line.postedAt()))
                    .toList(), statementPage.page(), statementPage.size(),
                    statementPage.totalElements());
        }
    }

    record StatementLineDto(long postingId, String entryRef, String description,
                            Direction direction, long amountMinor, String currency,
                            long resultingBalanceMinor, Instant postedAt) {
    }

    record InternalAccountResponse(
            UUID accountId,
            String ownerRef,
            String accountNumber,
            String accountType,
            String currency,
            String status
    ) {
        static InternalAccountResponse from(LedgerQueries.AccountView account) {
            return new InternalAccountResponse(
                    account.accountId(),
                    account.ownerRef(),
                    account.accountNumber(),
                    account.accountType(),
                    account.currency(),
                    account.status()
            );
        }
    }
}
