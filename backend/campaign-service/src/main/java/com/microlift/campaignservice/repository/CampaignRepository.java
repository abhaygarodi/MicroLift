package com.microlift.campaignservice.repository;

import com.microlift.campaignservice.entity.Campaign;
import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface CampaignRepository extends JpaRepository<Campaign, Long> {
    List<Campaign> findByBeneficiaryId(Long beneficiaryId);

    List<Campaign> findByStatus(Campaign.Status status);

    /**
     * The campaign, with its row locked until the transaction ends. A donation event that
     * changes the total meanwhile waits, so a decision taken on the total stays true.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT c FROM Campaign c WHERE c.id = :id")
    Optional<Campaign> findForUpdate(@Param("id") Long id);
}
