package org.example.fintech.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import org.example.fintech.model.JournalEntry;

public interface JournalEntryRepository extends JpaRepository<JournalEntry, Long> {

    List<JournalEntry> findByTransactionReference(String transactionReference);
}
