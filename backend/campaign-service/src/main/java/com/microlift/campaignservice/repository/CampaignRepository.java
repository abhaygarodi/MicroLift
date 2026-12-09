package com.microlift.campaignservice.repository;

import com.microlift.campaignservice.entity.Campaign;
import jakarta.persistence.LockModeType;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface CampaignRepository extends JpaRepository<Campaign, Long> {
    List<Campaign> findByBeneficiaryId(Long beneficiaryId);

    List<Campaign> findByStatus(Campaign.Status status);

    /**
     * Campaigns open for donations, most urgent first: those that end soonest, then of those
     * the one closest to its goal, then the oldest. Without a category, all of them.
     */
    @Query(value = "SELECT c FROM Campaign c WHERE c.status = :status AND (:category IS NULL OR c.category = :category)"
            + " ORDER BY CASE WHEN c.endDate IS NULL THEN 1 ELSE 0 END, c.endDate,"
            + " CASE WHEN c.goalAmountMinor IS NULL THEN 0.0 ELSE (c.raisedAmountMinor * 1.0) / c.goalAmountMinor END"
            + " DESC, c.id",
            countQuery = "SELECT COUNT(c) FROM Campaign c WHERE c.status = :status"
                    + " AND (:category IS NULL OR c.category = :category)")
    Page<Campaign> findByUrgency(@Param("status") Campaign.Status status,
            @Param("category") Campaign.Category category, Pageable pageable);

    /** Newest first. */
    Page<Campaign> findByStatusOrderByIdDesc(Campaign.Status status, Pageable pageable);

    /** Campaigns that hold money a payout can be made from, by title. */
    List<Campaign> findByStatusInAndRaisedAmountMinorGreaterThanOrderByTitleAscIdAsc(
            Collection<Campaign.Status> statuses, long raisedAmountMinor);

    /** How many campaigns there are and what they raised, per status and category. */
    @Query("SELECT new com.microlift.campaignservice.repository.CampaignTotals(c.status, c.category, COUNT(c),"
            + " SUM(c.raisedAmountMinor)) FROM Campaign c WHERE c.status IN :statuses"
            + " GROUP BY c.status, c.category")
    List<CampaignTotals> totals(@Param("statuses") Collection<Campaign.Status> statuses);

    /**
     * The campaign, with its row locked until the transaction ends. A donation event that
     * changes the total meanwhile waits, so a decision taken on the total stays true.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT c FROM Campaign c WHERE c.id = :id")
    Optional<Campaign> findForUpdate(@Param("id") Long id);
}
