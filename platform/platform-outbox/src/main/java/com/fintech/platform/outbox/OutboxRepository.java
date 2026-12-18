package com.fintech.platform.outbox;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface OutboxRepository extends JpaRepository<OutboxRecord, Long> {

    /**
     * Claims the next publishable batch. {@code SKIP LOCKED} lets multiple replicas
     * drain the backlog concurrently without publishing the same row twice in a tick.
     */
    @Query(value = """
            SELECT * FROM outbox
            WHERE published_at IS NULL AND dead_lettered = FALSE
            ORDER BY id
            LIMIT :batchSize
            FOR UPDATE SKIP LOCKED
            """, nativeQuery = true)
    List<OutboxRecord> lockNextBatch(@Param("batchSize") int batchSize);

    long countByPublishedAtIsNullAndDeadLetteredFalse();
}
