package com.fintech.platform.ledger.adapter.out.persistence;

import com.fintech.platform.ledger.application.port.in.LedgerQueries.BalanceView;
import com.fintech.platform.ledger.application.port.in.LedgerQueries.DriftRow;
import com.fintech.platform.ledger.application.port.in.LedgerQueries.ReconReport;
import com.fintech.platform.ledger.application.port.in.LedgerQueries.StatementLine;
import com.fintech.platform.ledger.application.port.in.LedgerQueries.StatementPage;
import com.fintech.platform.ledger.application.port.in.PostEntryUseCase.PostEntryResult;
import com.fintech.platform.ledger.application.port.in.PostEntryUseCase.PostingOutcome;
import com.fintech.platform.ledger.application.port.out.*;
import com.fintech.platform.ledger.domain.exception.DuplicateWriteException;
import com.fintech.platform.ledger.domain.model.Direction;
import com.fintech.platform.ledger.domain.model.LedgerAccount;
import com.fintech.platform.outbox.OutboxAppender;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Component;
import com.fintech.platform.ledger.application.port.out.AccountProvisioningPort;

import java.time.Instant;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Single persistence adapter implementing every outbound port. Uniqueness violations
 * are translated to domain {@link DuplicateWriteException}s here, at the flush point,
 * so the application layer never sees Spring DAO types.
 */
@Component
class LedgerPersistenceAdapter implements AccountPort, BalancePort, JournalPort, OutboxPort, QueryPort, AccountProvisioningPort {

    private static final String IDEMPOTENCY_CONSTRAINT = "uq_journal_idem";
    private static final String ENTRY_REF_CONSTRAINT = "uq_journal_entry_ref";

    private final AccountJpaRepository accounts;
    private final JournalJpaRepository journals;
    private final PostingJpaRepository postings;
    private final BalanceJpaRepository balances;
    private final OutboxAppender outboxAppender;
    private final AccountProvisioningJpaRepository accountProvisionings;

    LedgerPersistenceAdapter(AccountJpaRepository accounts, JournalJpaRepository journals,
                             PostingJpaRepository postings, BalanceJpaRepository balances,
                             OutboxAppender outboxAppender, AccountProvisioningJpaRepository accountProvisioningJpaRepository) {
        this.accounts = accounts;
        this.journals = journals;
        this.postings = postings;
        this.balances = balances;
        this.outboxAppender = outboxAppender;
        this.accountProvisionings=accountProvisioningJpaRepository;
    }

    // --- AccountPort ---

    @Override
    public void save(LedgerAccount account) {
        accounts.save(AccountEntity.fromDomain(account));
    }

    @Override
    public Optional<LedgerAccount> findById(UUID id) {
        return accounts.findById(id).map(AccountEntity::toDomain);
    }

    @Override
    public List<LedgerAccount> findAllByIds(Collection<UUID> ids) {
        return accounts.findAllById(ids).stream().map(AccountEntity::toDomain).toList();
    }

    @Override
    public boolean accountNumberExists(String accountNumber) {
        return accounts.existsByAccountNumber(accountNumber);
    }

    // --- BalancePort ---

    @Override
    public void initializeZero(UUID accountId, Instant now) {
        balances.save(new AccountBalanceEntity(accountId, 0L, null, now));
    }

    @Override
    public Map<UUID, Long> lockBalancesInOrder(List<UUID> sortedAccountIds) {
        return balances.lockAllByIdOrdered(sortedAccountIds).stream()
                .collect(Collectors.toMap(
                        AccountBalanceEntity::getAccountId,
                        AccountBalanceEntity::getBalanceMinor,
                        (a, b) -> a,
                        LinkedHashMap::new));
    }

    @Override
    public void updateBalances(Map<UUID, Long> newBalancesMinor, UUID lastEntryId, Instant now) {
        // Rows are already pessimistically locked and managed in this persistence
        // context; mutation flushes with the surrounding transaction.
        List<AccountBalanceEntity> rows = balances.findAllById(newBalancesMinor.keySet());
        for (AccountBalanceEntity row : rows) {
            row.applyNewBalance(newBalancesMinor.get(row.getAccountId()), lastEntryId, now);
        }
    }

    // --- JournalPort ---

    @Override
    public void saveEntry(NewEntry entry, List<PostingOutcome> outcomes) {
        try {
            journals.saveAndFlush(new JournalEntryEntity(entry.id(), entry.entryRef(),
                    entry.idempotencyKey(), entry.sourceService(), entry.description(),
                    entry.postedAt()));
        } catch (DataIntegrityViolationException e) {
            String cause = String.valueOf(e.getMostSpecificCause());
            if (cause.contains(IDEMPOTENCY_CONSTRAINT)) {
                throw new DuplicateWriteException(
                        DuplicateWriteException.Kind.IDEMPOTENCY_KEY, entry.idempotencyKey());
            }
            if (cause.contains(ENTRY_REF_CONSTRAINT)) {
                throw new DuplicateWriteException(
                        DuplicateWriteException.Kind.ENTRY_REF, entry.entryRef());
            }
            throw e;
        }
        postings.saveAll(outcomes.stream()
                .map(o -> new PostingEntity(entry.id(), o.accountId(),
                        String.valueOf(o.direction().code()), o.amountMinor(), o.currency(),
                        o.resultingBalanceMinor(), entry.postedAt()))
                .toList());
    }

    @Override
    public Optional<PostEntryResult> findByIdempotencyKey(String idempotencyKey) {
        return journals.findByIdempotencyKey(idempotencyKey).map(journal -> {
            List<PostingOutcome> outcomes = postings
                    .findByJournalEntryIdOrderByIdAsc(journal.getId()).stream()
                    .map(p -> new PostingOutcome(p.getAccountId(),
                            Direction.fromCode(p.getDirection().charAt(0)),
                            p.getAmountMinor(), p.getCurrency(), p.getResultingBalanceMinor()))
                    .toList();
            return new PostEntryResult(journal.getId(), journal.getEntryRef(),
                    journal.getPostedAt(), true, outcomes);
        });
    }

    // --- OutboxPort ---

    @Override
    public void append(List<OutboxMessage> messages) {
        outboxAppender.append(messages.stream()
                .map(m -> new OutboxAppender.PendingEvent(m.aggregateId(), m.eventType(),
                        m.eventVersion(), m.payload()))
                .toList());
    }

    // --- QueryPort ---

    @Override
    public Optional<BalanceView> balance(UUID accountId) {
        return balances.findById(accountId).flatMap(balance ->
                accounts.findById(accountId).map(account -> new BalanceView(
                        accountId, account.getAccountNumber(), balance.getBalanceMinor(),
                        account.getCurrency(), balance.getUpdatedAt())));
    }

    @Override
    public StatementPage statement(UUID accountId, Instant from, Instant to, int page, int size) {
        Page<PostingJpaRepository.StatementProjection> result =
                postings.statement(accountId, from, to, PageRequest.of(page, size));
        List<StatementLine> lines = result.getContent().stream()
                .map(row -> new StatementLine(row.getPostingId(), row.getEntryRef(),
                        row.getDescription(), Direction.fromCode(row.getDirection().charAt(0)),
                        row.getAmountMinor(), row.getCurrency(),
                        row.getResultingBalanceMinor(), row.getPostedAt()))
                .toList();
        return new StatementPage(lines, page, size, result.getTotalElements());
    }

    @Override
    public ReconReport recon() {
        PostingJpaRepository.ReconSumsProjection sums = postings.reconSums();
        List<DriftRow> drift = postings.drift().stream()
                .map(row -> new DriftRow(row.getAccountId(), row.getProjectedMinor(),
                        row.getJournalMinor()))
                .toList();
        return new ReconReport(sums.getDebits(), sums.getCredits(),
                sums.getDebits().equals(sums.getCredits()), drift);
    }
    // --- AccountProvisioningPort ---

    @Override
    public boolean reserveIfAbsent(
            String provisioningKey,
            UUID customerId,
            String productCode,
            Instant createdAt) {

        return accountProvisionings.reserveIfAbsent(
                provisioningKey,
                customerId,
                productCode,
                createdAt
        ) == 1;
    }

    @Override
    public Optional<ProvisioningRecord> findByCustomerIdAndProductCode(
            UUID customerId,
            String productCode) {

        return accountProvisionings.findByCustomerIdAndProductCode(
                customerId,
                productCode
        ).map(entity -> new ProvisioningRecord(
                entity.getProvisioningKey(),
                entity.getCustomerId(),
                entity.getProductCode(),
                entity.getAccountId(),
                entity.getCreatedAt()
        ));
    }

    @Override
    public void assignAccount(String provisioningKey, UUID accountId) {

        AccountProvisioningEntity entity = accountProvisionings.findById(provisioningKey)
                .orElseThrow(() -> new IllegalStateException(
                        "Account provisioning reservation not found: " + provisioningKey
                ));

        entity.assignAccount(accountId);
        accountProvisionings.save(entity);
    }

}
