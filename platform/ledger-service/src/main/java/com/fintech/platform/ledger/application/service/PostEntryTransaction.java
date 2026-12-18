package com.fintech.platform.ledger.application.service;

import com.fintech.platform.commons.id.Uuids;
import com.fintech.platform.commons.money.Money;
import com.fintech.platform.ledger.application.event.LedgerPostingRecorded;
import com.fintech.platform.ledger.application.port.in.PostEntryUseCase.PostEntryCommand;
import com.fintech.platform.ledger.application.port.in.PostEntryUseCase.PostEntryResult;
import com.fintech.platform.ledger.application.port.in.PostEntryUseCase.PostingOutcome;
import com.fintech.platform.ledger.application.port.out.AccountPort;
import com.fintech.platform.ledger.application.port.out.BalancePort;
import com.fintech.platform.ledger.application.port.out.JournalPort;
import com.fintech.platform.ledger.application.port.out.OutboxPort;
import com.fintech.platform.ledger.domain.exception.AccountNotFoundException;
import com.fintech.platform.ledger.domain.exception.InsufficientFundsException;
import com.fintech.platform.ledger.domain.model.LedgerAccount;
import com.fintech.platform.ledger.domain.model.Posting;
import com.fintech.platform.ledger.domain.service.EntryValidator;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Currency;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * The atomic posting unit: validate → lock balances (ascending id order) → apply →
 * persist journal + postings + projection + outbox — one database transaction, so the
 * journal, the balance projection, and the pending events can never diverge.
 *
 * <p>Kept separate from {@link PostEntryService} so the duplicate-key recovery path can
 * run <em>outside</em> this transaction (the failed transaction is rollback-only).
 */
@Service
public class PostEntryTransaction {

    private final EntryValidator entryValidator = new EntryValidator();
    private final AccountPort accountPort;
    private final BalancePort balancePort;
    private final JournalPort journalPort;
    private final OutboxPort outboxPort;
    private final Clock clock;

    public PostEntryTransaction(AccountPort accountPort, BalancePort balancePort,
                                JournalPort journalPort, OutboxPort outboxPort, Clock clock) {
        this.accountPort = accountPort;
        this.balancePort = balancePort;
        this.journalPort = journalPort;
        this.outboxPort = outboxPort;
        this.clock = clock;
    }

    @Transactional
    public PostEntryResult execute(PostEntryCommand command) {
        List<Posting> postings = toDomain(command);
        entryValidator.validate(postings);

        List<UUID> accountIds = postings.stream()
                .map(Posting::accountId).distinct().sorted().toList();
        Map<UUID, LedgerAccount> accounts = accountPort.findAllByIds(accountIds).stream()
                .collect(Collectors.toMap(LedgerAccount::id, Function.identity()));
        for (Posting posting : postings) {
            LedgerAccount account = accounts.get(posting.accountId());
            if (account == null) {
                throw new AccountNotFoundException(posting.accountId().toString());
            }
            account.ensurePostable(posting.amount().currency());
        }

        Map<UUID, Long> balances = new HashMap<>(balancePort.lockBalancesInOrder(accountIds));
        List<PostingOutcome> outcomes = new ArrayList<>(postings.size());
        for (Posting posting : postings) {
            LedgerAccount account = accounts.get(posting.accountId());
            long resulting = Math.addExact(
                    balances.get(posting.accountId()), posting.signedMinorUnits());
            if (resulting < 0 && !account.allowNegative()) {
                throw new InsufficientFundsException(account.accountNumber());
            }
            balances.put(posting.accountId(), resulting);
            outcomes.add(new PostingOutcome(
                    posting.accountId(), posting.direction(), posting.amount().minorUnits(),
                    posting.amount().currency().getCurrencyCode(), resulting));
        }

        UUID entryId = Uuids.v7();
        Instant postedAt = clock.instant();
        journalPort.saveEntry(new JournalPort.NewEntry(entryId, command.entryRef(),
                command.idempotencyKey(), command.sourceService(), command.description(),
                postedAt), outcomes);
        balancePort.updateBalances(balances, entryId, postedAt);
        outboxPort.append(outcomes.stream()
                .map(outcome -> toOutboxMessage(entryId, command.entryRef(), outcome, postedAt))
                .toList());
        return new PostEntryResult(entryId, command.entryRef(), postedAt, false, outcomes);
    }

    private static List<Posting> toDomain(PostEntryCommand command) {
        return command.postings().stream()
                .map(p -> new Posting(p.accountId(), p.direction(),
                        Money.ofMinor(p.amountMinor(), Currency.getInstance(p.currency()))))
                .toList();
    }

    private static OutboxPort.OutboxMessage toOutboxMessage(UUID entryId, String entryRef,
                                                            PostingOutcome outcome, Instant postedAt) {
        return new OutboxPort.OutboxMessage(
                outcome.accountId().toString(),
                LedgerPostingRecorded.TYPE,
                LedgerPostingRecorded.VERSION,
                new LedgerPostingRecorded(entryId, entryRef, outcome.accountId(),
                        outcome.direction().name(), outcome.amountMinor(), outcome.currency(),
                        outcome.resultingBalanceMinor(), postedAt),
                postedAt);
    }
}
