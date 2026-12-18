package com.fintech.platform.customer.adapter.out.persistence;

import com.fintech.platform.customer.domain.model.DocumentStatus;
import com.fintech.platform.customer.domain.model.DocumentType;
import com.fintech.platform.customer.domain.model.KycStatus;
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

interface CustomerJpaRepository extends JpaRepository<CustomerEntity, UUID> {

    Optional<CustomerEntity> findByUserId(UUID userId);

    Page<CustomerEntity> findByKycStatusOrderByUpdatedAtAsc(KycStatus status, Pageable pageable);

    long countByKycStatus(KycStatus status);

    /**
     * Status CAS: concurrent reviewer clicks produce exactly one decision.
     *
     * <p>{@code flushAutomatically}/{@code clearAutomatically} are load-bearing: a bulk
     * update bypasses the persistence context, so without clearing it a read-back in
     * the same transaction would return the stale cached entity.
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            update CustomerEntity c
            set c.kycStatus = :next, c.kycRejectionReason = :reason,
                c.kycDecidedBy = :decidedBy,
                c.kycDecidedAt = case when :decidedBy is null then c.kycDecidedAt else :now end,
                c.updatedAt = :now, c.version = c.version + 1
            where c.id = :id and c.kycStatus = :expected
            """)
    int transitionKyc(@Param("id") UUID id, @Param("expected") KycStatus expected,
                      @Param("next") KycStatus next, @Param("reason") String reason,
                      @Param("decidedBy") String decidedBy, @Param("now") Instant now);
}

interface DocumentJpaRepository extends JpaRepository<DocumentEntity, UUID> {

    List<DocumentEntity> findByCustomerIdOrderByCreatedAtAsc(UUID customerId);

    @Query("""
            select distinct d.type from DocumentEntity d
            where d.customerId = :customerId and d.status = :status
            """)
    List<DocumentType> uploadedTypes(@Param("customerId") UUID customerId,
                                     @Param("status") DocumentStatus status);
}
