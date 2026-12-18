package com.fintech.platform.ledger.adapter.in.rest;

import com.fintech.platform.ledger.adapter.in.rest.LedgerDtos.AccountResponse;
import com.fintech.platform.ledger.adapter.in.rest.LedgerDtos.BalanceResponse;
import com.fintech.platform.ledger.adapter.in.rest.LedgerDtos.CreateAccountRequest;
import com.fintech.platform.ledger.adapter.in.rest.LedgerDtos.PostEntryRequest;
import com.fintech.platform.ledger.adapter.in.rest.LedgerDtos.PostEntryResponse;
import com.fintech.platform.ledger.adapter.in.rest.LedgerDtos.StatementResponse;
import com.fintech.platform.ledger.application.port.in.CreateAccountUseCase;
import com.fintech.platform.ledger.application.port.in.LedgerQueries;
import com.fintech.platform.ledger.application.port.in.LedgerQueries.ReconReport;
import com.fintech.platform.ledger.application.port.in.PostEntryUseCase;
import com.fintech.platform.ledger.application.port.in.PostEntryUseCase.PostEntryResult;
import com.fintech.platform.ledger.adapter.in.rest.LedgerDtos.InternalAccountResponse;
import jakarta.validation.Valid;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.UUID;

@RestController
@RequestMapping("/v1")
class LedgerController {

    private final CreateAccountUseCase createAccount;
    private final PostEntryUseCase postEntry;
    private final LedgerQueries queries;

    LedgerController(CreateAccountUseCase createAccount, PostEntryUseCase postEntry,
                     LedgerQueries queries) {
        this.createAccount = createAccount;
        this.postEntry = postEntry;
        this.queries = queries;
    }

    @PostMapping("/accounts")
    @ResponseStatus(HttpStatus.CREATED)
    AccountResponse createAccount(@Valid @RequestBody CreateAccountRequest request) {
        return AccountResponse.from(createAccount.create(request.toCommand()));
    }

    /** 201 for a fresh posting, 200 for an idempotent replay of a previous one. */
    @PostMapping("/entries")
    ResponseEntity<PostEntryResponse> postEntry(@Valid @RequestBody PostEntryRequest request) {
        PostEntryResult result = postEntry.post(request.toCommand());
        return ResponseEntity
                .status(result.replay() ? HttpStatus.OK : HttpStatus.CREATED)
                .body(PostEntryResponse.from(result));
    }

    @GetMapping("/accounts/{accountId}/balance")
    BalanceResponse balance(@PathVariable UUID accountId) {
        return BalanceResponse.from(queries.balance(accountId));
    }

    @GetMapping("/accounts/{accountId}/statement")
    StatementResponse statement(
            @PathVariable UUID accountId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant to,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "50") int size) {
        Instant effectiveFrom = from != null ? from : Instant.EPOCH;
        Instant effectiveTo = to != null ? to : Instant.now().plusSeconds(1);
        int cappedSize = Math.min(size, 200);
        return StatementResponse.from(
                queries.statement(accountId, effectiveFrom, effectiveTo, page, cappedSize));
    }

    @GetMapping("/recon/daily")
    ReconReport recon() {
        return queries.recon();
    }

    @GetMapping("/internal/accounts/{accountId}")
    InternalAccountResponse account(@PathVariable UUID accountId) {
        return InternalAccountResponse.from(queries.account(accountId));
    }
}
