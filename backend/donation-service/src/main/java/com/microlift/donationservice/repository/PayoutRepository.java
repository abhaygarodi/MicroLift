package com.microlift.donationservice.repository;

import com.microlift.donationservice.entity.Payout;
import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface PayoutRepository extends JpaRepository<Payout, Long> {

    List<Payout> findByBeneficiaryIdOrderByIdDesc(Long beneficiaryId);

    List<Payout> findByCampaignIdOrderByIdDesc(Long campaignId);

    List<Payout> findAllByOrderByIdDesc();

    boolean existsByTransactionReference(String transactionReference);

    /** Locks the row, so two administrators acting on the same payout are handled one after the other. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from Payout p where p.id = :id")
    Optional<Payout> findByIdForUpdate(@Param("id") Long id);
}
