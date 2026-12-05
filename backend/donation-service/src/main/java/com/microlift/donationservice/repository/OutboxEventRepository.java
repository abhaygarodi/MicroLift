package com.microlift.donationservice.repository;

import com.microlift.donationservice.entity.OutboxEvent;
import java.time.Instant;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface OutboxEventRepository extends JpaRepository<OutboxEvent, Long> {

    /**
     * The oldest events not sent yet, locked for this publisher. {@code SKIP LOCKED} lets
     * several instances of the service publish side by side without sending the same row.
     */
    @Query(value = "SELECT * FROM outbox_events WHERE published_at IS NULL ORDER BY id LIMIT :batch FOR UPDATE SKIP LOCKED",
            nativeQuery = true)
    List<OutboxEvent> lockNextUnpublished(@Param("batch") int batch);

    long countByPublishedAtIsNull();

    /** Events that have been waiting to be sent since before the given moment. */
    long countByPublishedAtIsNullAndCreatedAtBefore(Instant before);
}
