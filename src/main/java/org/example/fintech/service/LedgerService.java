package org.example.fintech.service;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import java.math.BigDecimal;
import org.example.fintech.model.Account;
import org.example.fintech.model.JournalEntry;
import org.example.fintech.model.Posting;
import org.example.fintech.model.enums.PostingDirection;
import org.example.fintech.repository.JournalEntryRepository;
import org.example.fintech.repository.PostingRepository;

/**
 * Single write-path for money movement. Every movement is recorded as one
 * journal entry with a balanced DEBIT/CREDIT posting pair, and the cached
 * account balances are adjusted in the same database transaction.
 */
@Service
@RequiredArgsConstructor
public class LedgerService {

    private final JournalEntryRepository journalEntryRepository;
    private final PostingRepository postingRepository;

    @Transactional(propagation = Propagation.MANDATORY)
    public void post(String transactionReference, String description,
                     Account debitAccount, Account creditAccount, BigDecimal amount) {
        if (amount.signum() <= 0) {
            throw new IllegalArgumentException("Ledger postings must have a positive amount");
        }
        JournalEntry entry = journalEntryRepository.save(JournalEntry.builder()
                .transactionReference(transactionReference)
                .description(description)
                .build());
        postingRepository.save(Posting.builder()
                .journalEntry(entry)
                .account(debitAccount)
                .direction(PostingDirection.DEBIT)
                .amount(amount)
                .build());
        postingRepository.save(Posting.builder()
                .journalEntry(entry)
                .account(creditAccount)
                .direction(PostingDirection.CREDIT)
                .amount(amount)
                .build());
        debitAccount.setBalance(debitAccount.getBalance().subtract(amount));
        creditAccount.setBalance(creditAccount.getBalance().add(amount));
    }
}
