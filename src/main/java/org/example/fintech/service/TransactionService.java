package org.example.fintech.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.example.fintech.dto.request.MoneyRequest;
import org.example.fintech.dto.request.TransferRequest;
import org.example.fintech.dto.response.TransactionResponse;
import org.example.fintech.dto.response.TransactionResult;
import org.example.fintech.event.EventPublisher;
import org.example.fintech.event.TransactionEvent;
import org.example.fintech.exception.ApiException;
import org.example.fintech.model.Account;
import org.example.fintech.model.TransactionRecord;
import org.example.fintech.model.User;
import org.example.fintech.model.enums.AccountStatus;
import org.example.fintech.model.enums.AuditAction;
import org.example.fintech.model.enums.TransactionStatus;
import org.example.fintech.model.enums.TransactionType;
import org.example.fintech.repository.AccountRepository;
import org.example.fintech.repository.TransactionRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Customer-facing money movements. Every operation locks the affected account
 * rows in ascending id order, posts a balanced ledger entry, registers the
 * idempotency key and publishes a domain event — all in one transaction.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class TransactionService {

    /** Double-entry counterparty for external money in/out (deposits and withdrawals). */
    public static final String SYSTEM_CASH_ACCOUNT = "SYS-CASH-USD";

    private final AccountRepository accountRepository;
    private final TransactionRepository transactionRepository;
    private final UserService userService;
    private final LedgerService ledgerService;
    private final IdempotencyService idempotencyService;
    private final EventPublisher eventPublisher;
    private final AuditService auditService;

    // ---- request-DTO entry points (controllers) ---------------------------

    @Transactional
    public TransactionResult deposit(String username, MoneyRequest request, String idempotencyKey) {
        return deposit(username, request.accountNumber(), request.amount(), request.description(), idempotencyKey);
    }

    @Transactional
    public TransactionResult withdraw(String username, MoneyRequest request, String idempotencyKey) {
        return withdraw(username, request.accountNumber(), request.amount(), request.description(), idempotencyKey);
    }

    @Transactional
    public TransactionResult transfer(String username, TransferRequest request, String idempotencyKey) {
        return transfer(username, request.sourceAccountNumber(), request.destinationAccountNumber(),
                request.amount(), request.description(), idempotencyKey);
    }

    // ---- core operations ---------------------------------------------------

    @Transactional
    public TransactionResult deposit(String username, String accountNumber, BigDecimal amount,
                                     String description, String idempotencyKey) {
        User user = userService.requireByUsername(username);
        TransactionResult replay = replayedResult(idempotencyKey, user, TransactionType.DEPOSIT);
        if (replay != null) {
            return replay;
        }
        Long targetId = requireAccountId(accountNumber);
        Long systemId = requireAccountId(SYSTEM_CASH_ACCOUNT);
        Map<Long, Account> locked = lockAccounts(targetId, systemId);
        Account target = locked.get(targetId);
        Account system = locked.get(systemId);
        requireOwnership(target, user);
        requireActive(target);

        TransactionRecord txn = saveTransaction(TransactionType.DEPOSIT, system, target, amount,
                description != null ? description : "Deposit");
        ledgerService.post(txn.getReference(), "Deposit into " + target.getAccountNumber(), system, target, amount);
        finish(txn, idempotencyKey, user);
        return TransactionResult.fresh(txn);
    }

    @Transactional
    public TransactionResult withdraw(String username, String accountNumber, BigDecimal amount,
                                      String description, String idempotencyKey) {
        User user = userService.requireByUsername(username);
        TransactionResult replay = replayedResult(idempotencyKey, user, TransactionType.WITHDRAWAL);
        if (replay != null) {
            return replay;
        }
        Long sourceId = requireAccountId(accountNumber);
        Long systemId = requireAccountId(SYSTEM_CASH_ACCOUNT);
        Map<Long, Account> locked = lockAccounts(sourceId, systemId);
        Account source = locked.get(sourceId);
        Account system = locked.get(systemId);
        requireOwnership(source, user);
        requireActive(source);
        requireSufficientFunds(source, amount);

        TransactionRecord txn = saveTransaction(TransactionType.WITHDRAWAL, source, system, amount,
                description != null ? description : "Withdrawal");
        ledgerService.post(txn.getReference(), "Withdrawal from " + source.getAccountNumber(), source, system, amount);
        finish(txn, idempotencyKey, user);
        return TransactionResult.fresh(txn);
    }

    @Transactional
    public TransactionResult transfer(String username, String sourceAccountNumber, String destinationAccountNumber,
                                      BigDecimal amount, String description, String idempotencyKey) {
        User user = userService.requireByUsername(username);
        TransactionResult replay = replayedResult(idempotencyKey, user, TransactionType.TRANSFER);
        if (replay != null) {
            return replay;
        }
        if (sourceAccountNumber.equals(destinationAccountNumber)) {
            throw ApiException.badRequest("Source and destination accounts must differ");
        }
        Long sourceId = requireAccountId(sourceAccountNumber);
        Long destinationId = requireAccountId(destinationAccountNumber);
        Map<Long, Account> locked = lockAccounts(sourceId, destinationId);
        Account source = locked.get(sourceId);
        Account destination = locked.get(destinationId);
        requireOwnership(source, user);
        requireActive(source);
        requireActive(destination);
        if (destination.isSystemAccount()) {
            throw ApiException.unprocessable("Transfers to system accounts are not allowed");
        }
        if (!source.getCurrency().equals(destination.getCurrency())) {
            throw ApiException.unprocessable("Currency mismatch between accounts");
        }
        requireSufficientFunds(source, amount);

        TransactionRecord txn = saveTransaction(TransactionType.TRANSFER, source, destination, amount,
                description != null ? description : "Transfer");
        ledgerService.post(txn.getReference(),
                "Transfer " + source.getAccountNumber() + " -> " + destination.getAccountNumber(),
                source, destination, amount);
        finish(txn, idempotencyKey, user);
        return TransactionResult.fresh(txn);
    }

    @Transactional(readOnly = true)
    public List<TransactionResponse> history(String username, String accountNumber) {
        User user = userService.requireByUsername(username);
        Account account = accountRepository.findByAccountNumber(accountNumber)
                .orElseThrow(() -> ApiException.notFound("Account not found"));
        requireOwnership(account, user);
        return transactionRepository
                .findBySourceAccountIdOrDestinationAccountIdOrderByCreatedAtDesc(account.getId(), account.getId())
                .stream()
                .map(TransactionResponse::from)
                .toList();
    }

    // ---- helpers -----------------------------------------------------------

    private TransactionResult replayedResult(String idempotencyKey, User user, TransactionType type) {
        TransactionResult replay = idempotencyService.findTransactionId(idempotencyKey, user.getId())
                .flatMap(transactionRepository::findById)
                .map(TransactionResult::replayed)
                .orElse(null);
        if (replay != null) {
            log.info("idempotent replay user={} type={} key={} ref={}",
                    user.getUsername(), type, idempotencyKey, replay.response().reference());
        }
        return replay;
    }

    private Long requireAccountId(String accountNumber) {
        return accountRepository.findIdByAccountNumber(accountNumber)
                .orElseThrow(() -> ApiException.notFound("Account not found: " + accountNumber));
    }

    /** Locks both rows in ascending id order to avoid deadlocks between concurrent transfers. */
    private Map<Long, Account> lockAccounts(Long firstId, Long secondId) {
        Map<Long, Account> result = new HashMap<>();
        for (Long id : List.of(Math.min(firstId, secondId), Math.max(firstId, secondId))) {
            result.put(id, accountRepository.findByIdForUpdate(id)
                    .orElseThrow(() -> ApiException.notFound("Account not found")));
        }
        return result;
    }

    private void requireOwnership(Account account, User user) {
        if (!account.isOwnedBy(user)) {
            log.warn("cross-user account access denied user={} account={}", user.getUsername(), account.getAccountNumber());
            throw ApiException.forbidden("Not your account");
        }
    }

    private void requireActive(Account account) {
        if (account.getStatus() != AccountStatus.ACTIVE) {
            throw ApiException.unprocessable("Account " + account.getAccountNumber() + " is not active");
        }
    }

    private void requireSufficientFunds(Account account, BigDecimal amount) {
        if (account.getBalance().compareTo(amount) < 0) {
            log.warn("insufficient funds account={} balance={} requested={}",
                    account.getAccountNumber(), account.getBalance(), amount);
            throw ApiException.unprocessable("Insufficient funds");
        }
    }

    private TransactionRecord saveTransaction(TransactionType type, Account source, Account destination,
                                              BigDecimal amount, String description) {
        return transactionRepository.save(TransactionRecord.builder()
                .reference(UUID.randomUUID().toString())
                .type(type)
                .status(TransactionStatus.COMPLETED)
                .sourceAccount(source)
                .destinationAccount(destination)
                .amount(amount)
                .currency(source.getCurrency())
                .description(description)
                .build());
    }

    private void finish(TransactionRecord txn, String idempotencyKey, User user) {
        idempotencyService.register(idempotencyKey, user.getId(), txn.getId());
        eventPublisher.publish(new TransactionEvent(
                txn.getReference(),
                txn.getType().name(),
                txn.getSourceAccount() != null ? txn.getSourceAccount().getAccountNumber() : null,
                txn.getDestinationAccount() != null ? txn.getDestinationAccount().getAccountNumber() : null,
                txn.getAmount(),
                txn.getCurrency(),
                txn.getSourceAccount() != null ? txn.getSourceAccount().getOwner().getId() : null,
                txn.getDestinationAccount() != null ? txn.getDestinationAccount().getOwner().getId() : null,
                LocalDateTime.now()));
        auditService.record(user.getUsername(), AuditAction.valueOf(txn.getType().name()),
                "ref=" + txn.getReference() + " amount=" + txn.getAmount() + " " + txn.getCurrency());
        log.info("transaction completed user={} type={} ref={} amount={} {} source={} destination={}",
                user.getUsername(), txn.getType(), txn.getReference(), txn.getAmount(), txn.getCurrency(),
                txn.getSourceAccount() != null ? txn.getSourceAccount().getAccountNumber() : "-",
                txn.getDestinationAccount() != null ? txn.getDestinationAccount().getAccountNumber() : "-");
    }
}
