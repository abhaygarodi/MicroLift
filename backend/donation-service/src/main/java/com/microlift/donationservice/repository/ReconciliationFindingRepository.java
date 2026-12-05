package com.microlift.donationservice.repository;

import com.microlift.donationservice.entity.ReconciliationFinding;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ReconciliationFindingRepository extends JpaRepository<ReconciliationFinding, Long> {

    List<ReconciliationFinding> findByRunIdOrderByIdAsc(Long runId);
}
