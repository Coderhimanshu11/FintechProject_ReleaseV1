package com.fintech.platform.ledger.adapter.out.persistence;

import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

interface AccountJpaRepository extends JpaRepository<AccountEntity, UUID> {

    boolean existsByAccountNumber(String accountNumber);
}

interface JournalJpaRepository extends JpaRepository<JournalEntryEntity, UUID> {

    Optional<JournalEntryEntity> findByIdempotencyKey(String idempotencyKey);
}

interface PostingJpaRepository extends JpaRepository<PostingEntity, Long> {

    List<PostingEntity> findByJournalEntryIdOrderByIdAsc(UUID journalEntryId);

    interface StatementProjection {
        Long getPostingId();

        String getEntryRef();

        String getDescription();

        String getDirection();

        Long getAmountMinor();

        String getCurrency();

        Long getResultingBalanceMinor();

        Instant getPostedAt();
    }

    @Query("""
            select p.id as postingId, j.entryRef as entryRef, j.description as description,
                   p.direction as direction, p.amountMinor as amountMinor, p.currency as currency,
                   p.resultingBalanceMinor as resultingBalanceMinor, j.postedAt as postedAt
            from PostingEntity p join JournalEntryEntity j on p.journalEntryId = j.id
            where p.accountId = :accountId and j.postedAt >= :from and j.postedAt < :to
            order by p.id desc
            """)
    Page<StatementProjection> statement(@Param("accountId") UUID accountId,
                                        @Param("from") Instant from,
                                        @Param("to") Instant to,
                                        Pageable pageable);

    interface ReconSumsProjection {
        Long getDebits();

        Long getCredits();
    }

    @Query(value = """
            SELECT COALESCE(SUM(amount_minor) FILTER (WHERE direction = 'D'), 0) AS debits,
                   COALESCE(SUM(amount_minor) FILTER (WHERE direction = 'C'), 0) AS credits
            FROM postings
            """, nativeQuery = true)
    ReconSumsProjection reconSums();

    interface DriftProjection {
        UUID getAccountId();

        Long getProjectedMinor();

        Long getJournalMinor();
    }

    @Query(value = """
            SELECT b.account_id AS accountId,
                   b.balance_minor AS projectedMinor,
                   COALESCE(SUM(CASE WHEN p.direction = 'C' THEN p.amount_minor
                                     ELSE -p.amount_minor END), 0) AS journalMinor
            FROM account_balances b
            LEFT JOIN postings p ON p.account_id = b.account_id
            GROUP BY b.account_id, b.balance_minor
            HAVING b.balance_minor <> COALESCE(SUM(CASE WHEN p.direction = 'C' THEN p.amount_minor
                                                        ELSE -p.amount_minor END), 0)
            """, nativeQuery = true)
    List<DriftProjection> drift();
}

/**
 * Outbox persistence now lives in the shared {@code platform-outbox} module.
 */
interface BalanceJpaRepository extends JpaRepository<AccountBalanceEntity, UUID> {

    /**
     * Locks balance rows for update. The {@code order by} makes the lock acquisition
     * order deterministic (ascending account id) — the platform's deadlock prevention.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select b from AccountBalanceEntity b where b.accountId in :ids order by b.accountId")
    List<AccountBalanceEntity> lockAllByIdOrdered(@Param("ids") Collection<UUID> ids);
}

interface AccountProvisioningJpaRepository
        extends JpaRepository<AccountProvisioningEntity, String> {

    @Modifying
    @Query(value = """
            INSERT INTO account_provisioning (
                provisioning_key,
                customer_id,
                product_code,
                account_id,
                created_at
            )
            VALUES (
                :provisioningKey,
                :customerId,
                :productCode,
                NULL,
                :createdAt
            )
            ON CONFLICT DO NOTHING
            """, nativeQuery = true)
    int reserveIfAbsent(
            @Param("provisioningKey") String provisioningKey,
            @Param("customerId") UUID customerId,
            @Param("productCode") String productCode,
            @Param("createdAt") Instant createdAt);

    Optional<AccountProvisioningEntity> findByCustomerIdAndProductCode(
            UUID customerId,
            String productCode);
}

