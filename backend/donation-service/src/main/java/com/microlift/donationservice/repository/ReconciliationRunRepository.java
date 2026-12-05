package com.microlift.donationservice.repository;

import com.microlift.donationservice.entity.ReconciliationRun;
import java.time.Instant;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ReconciliationRunRepository extends JpaRepository<ReconciliationRun, Long> {

    List<ReconciliationRun> findTop30ByOrderByIdDesc();

    boolean existsByStatusAndStartedAtAfter(ReconciliationRun.Status status, Instant after);

    /** Closes runs that were never finished, which happens when the service stops in the middle of one. */
    @Modifying
    @Query("update ReconciliationRun r set r.status = com.microlift.donationservice.entity.ReconciliationRun.Status.INCOMPLETE,"
            + " r.finishedAt = :now where r.status = com.microlift.donationservice.entity.ReconciliationRun.Status.RUNNING"
            + " and r.startedAt < :before")
    int closeAbandoned(@Param("before") Instant before, @Param("now") Instant now);
}
