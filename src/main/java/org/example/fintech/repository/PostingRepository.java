package org.example.fintech.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import org.example.fintech.model.Posting;

public interface PostingRepository extends JpaRepository<Posting, Long> {

    List<Posting> findByJournalEntryId(Long journalEntryId);

    List<Posting> findByAccountId(Long accountId);
}
