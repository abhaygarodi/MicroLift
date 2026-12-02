package com.microlift.donationservice.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * One row of the donation ledger: money a donor paid, or tried to pay, to a campaign. This
 * table is the record of what was received; campaign totals are derived from it.
 */
@Entity
@Table(name = "donations")
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class Donation {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** The amount in paise. */
    @Column(nullable = false)
    private long amountMinor;

    @Column(nullable = false, length = 3)
    private String currency;

    @Column(nullable = false)
    private Long donorId;

    @Column(nullable = false)
    private Long campaignId;

    private boolean isAnonymous;

    /** Whose campaign it was and what it was called when the donation was started; used for the emails. */
    private Long beneficiaryId;

    private String campaignTitle;

    private String paymentMethod;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(nullable = false, length = 32)
    private Status status;

    /** Which payment gateway took the money, for example RAZORPAY. */
    @Column(length = 20)
    private String gateway;

    @Column(length = 64)
    private String gatewayOrderId;

    @Column(length = 64)
    private String gatewayPaymentId;

    /** What the gateway kept for itself, in paise, and the tax on that. */
    @Column(nullable = false)
    private long feeMinor;

    @Column(nullable = false)
    private long taxMinor;

    @Column(length = 80)
    private String idempotencyKey;

    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    private Instant capturedAt;

    private String failureReason;

    @Version
    private long version;

    @PrePersist
    protected void onCreate() {
        if (createdAt == null) {
            createdAt = Instant.now();
        }
    }

    /**
     * PENDING: an order exists, no money yet. CAPTURED: the gateway holds the money.
     * FAILED: the payment did not go through. REFUNDED: the money went back to the donor.
     */
    public enum Status {
        PENDING,
        CAPTURED,
        FAILED,
        REFUNDED
    }
}
