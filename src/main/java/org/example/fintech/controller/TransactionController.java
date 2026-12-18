package org.example.fintech.controller;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.example.fintech.dto.request.MoneyRequest;
import org.example.fintech.dto.request.TransferRequest;
import org.example.fintech.dto.response.TransactionResponse;
import org.example.fintech.dto.response.TransactionResult;
import org.example.fintech.service.TransactionService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import java.security.Principal;
import java.util.List;

/**
 * Money movement endpoints. All three POSTs accept an optional
 * {@code Idempotency-Key} header; a replay returns the original transaction
 * with 200 instead of 201.
 */
@RestController
@RequestMapping("/api/v1/transactions")
@RequiredArgsConstructor
public class TransactionController {

    private static final String IDEMPOTENCY_HEADER = "Idempotency-Key";

    private final TransactionService transactionService;

    @PostMapping("/deposit")
    public ResponseEntity<TransactionResponse> deposit(
            Principal principal,
            @Valid @RequestBody MoneyRequest request,
            @RequestHeader(value = IDEMPOTENCY_HEADER, required = false) String idempotencyKey) {
        return toResponse(transactionService.deposit(principal.getName(), request, idempotencyKey));
    }

    @PostMapping("/withdraw")
    public ResponseEntity<TransactionResponse> withdraw(
            Principal principal,
            @Valid @RequestBody MoneyRequest request,
            @RequestHeader(value = IDEMPOTENCY_HEADER, required = false) String idempotencyKey) {
        return toResponse(transactionService.withdraw(principal.getName(), request, idempotencyKey));
    }

    @PostMapping("/transfer")
    public ResponseEntity<TransactionResponse> transfer(
            Principal principal,
            @Valid @RequestBody TransferRequest request,
            @RequestHeader(value = IDEMPOTENCY_HEADER, required = false) String idempotencyKey) {
        return toResponse(transactionService.transfer(principal.getName(), request, idempotencyKey));
    }

    @GetMapping
    public List<TransactionResponse> history(Principal principal, @RequestParam String accountNumber) {
        return transactionService.history(principal.getName(), accountNumber);
    }

    private static ResponseEntity<TransactionResponse> toResponse(TransactionResult result) {
        return ResponseEntity
                .status(result.replay() ? HttpStatus.OK : HttpStatus.CREATED)
                .body(result.response());
    }
}
