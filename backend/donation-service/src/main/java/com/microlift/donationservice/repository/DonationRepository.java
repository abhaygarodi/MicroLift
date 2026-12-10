package com.microlift.donationservice.repository;

import com.microlift.donationservice.entity.Donation;
import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface DonationRepository extends JpaRepository<Donation, Long> {

    List<Donation> findByDonorIdOrderByCreatedAtDesc(Long donorId);

    List<Donation> findByCampaignIdAndStatusOrderByCapturedAtDesc(Long campaignId, Donation.Status status);

    Optional<Donation> findByDonorIdAndIdempotencyKey(Long donorId, String idempotencyKey);

    Optional<Donation> findByGatewayOrderId(String gatewayOrderId);

    Optional<Donation> findByGatewayPaymentId(String gatewayPaymentId);

    /**
     * Locks the row, so a confirmation from the browser and a notification from the gateway
     * about the same payment are handled one after the other.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select d from Donation d where d.gatewayOrderId = :orderId")
    Optional<Donation> findByGatewayOrderIdForUpdate(@Param("orderId") String orderId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select d from Donation d where d.gatewayPaymentId = :paymentId")
    Optional<Donation> findByGatewayPaymentIdForUpdate(@Param("paymentId") String paymentId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select d from Donation d where d.id = :id")
    Optional<Donation> findByIdForUpdate(@Param("id") Long id);

    /** The oldest donations still in a state since before the given moment. */
    List<Donation> findByStatusAndCreatedAtBeforeOrderByCreatedAtAsc(Donation.Status status, Instant before, Limit limit);

    /**
     * Donations in a state, taken by one provider in a time range (both ends included), with an
     * ID above {@code afterId}, in ID order: one page at a time, for the reconciliation.
     */
    List<Donation> findByStatusAndGatewayAndCapturedAtBetweenAndIdGreaterThanOrderByIdAsc(Donation.Status status,
            String gateway, Instant from, Instant to, Long afterId, Limit limit);

    @Query("select coalesce(sum(d.amountMinor), 0) from Donation d where d.campaignId = :campaignId and d.status = :status")
    long sumByCampaignAndStatus(@Param("campaignId") Long campaignId, @Param("status") Donation.Status status);
}
