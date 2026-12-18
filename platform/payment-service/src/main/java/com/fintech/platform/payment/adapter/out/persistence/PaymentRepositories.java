package com.fintech.platform.payment.adapter.out.persistence;

import com.fintech.platform.payment.domain.model.PaymentStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

interface PaymentJpaRepository extends JpaRepository<PaymentEntity, UUID> {

    Optional<PaymentEntity> findByClientIdempotencyKey(String clientIdempotencyKey);

    /** Status CAS — the saga's only way to advance; losers get rowcount 0. */
    // Bulk updates bypass the persistence context; clearing it keeps any read-back in
    // the same transaction from seeing stale cached state.
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            update PaymentEntity p
            set p.status = :next, p.updatedAt = :now, p.version = p.version + 1
            where p.id = :id and p.status = :expected
            """)
    int advanceStatus(@Param("id") UUID id, @Param("expected") PaymentStatus expected,
                      @Param("next") PaymentStatus next, @Param("now") Instant now);

    // Bulk updates bypass the persistence context; clearing it keeps any read-back in
    // the same transaction from seeing stale cached state.
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            update PaymentEntity p
            set p.status = :next, p.ledgerEntryId = :entryId, p.updatedAt = :now,
                p.version = p.version + 1
            where p.id = :id and p.status = :expected
            """)
    int markPosted(@Param("id") UUID id, @Param("expected") PaymentStatus expected,
                   @Param("next") PaymentStatus next, @Param("entryId") UUID entryId,
                   @Param("now") Instant now);

    // Bulk updates bypass the persistence context; clearing it keeps any read-back in
    // the same transaction from seeing stale cached state.
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            update PaymentEntity p
            set p.status = :failed, p.failureReason = :reason, p.updatedAt = :now,
                p.version = p.version + 1
            where p.id = :id and p.status not in (:terminal)
            """)
    int markFailed(@Param("id") UUID id, @Param("failed") PaymentStatus failed,
                   @Param("reason") String reason, @Param("now") Instant now,
                   @Param("terminal") List<PaymentStatus> terminal);

    @Query("""
            select coalesce(sum(p.amountMinor), 0) from PaymentEntity p
            where p.sourceAccountId = :accountId and p.createdAt >= :since
              and p.status <> :failed
            """)
    long dailyOutflow(@Param("accountId") UUID accountId, @Param("since") Instant since,
                      @Param("failed") PaymentStatus failed);

    @Query("""
            select p from PaymentEntity p
            where p.status in (:resumable) and p.updatedAt < :idleSince
            order by p.updatedAt asc
            """)
    List<PaymentEntity> findResumable(@Param("resumable") List<PaymentStatus> resumable,
                                      @Param("idleSince") Instant idleSince, Pageable pageable);

    Page<PaymentEntity> findBySourceAccountIdOrDestinationAccountIdOrderByCreatedAtDesc(
            UUID source, UUID destination, Pageable pageable);
}
// Outbox persistence lives in the shared platform-outbox module.
