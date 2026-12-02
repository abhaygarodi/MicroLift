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

/** Money of one campaign paid, or to be paid, to its beneficiary. */
@Entity
@Table(name = "payouts")
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class Payout {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** The campaign whose money this is. Empty only on rows older than this rule. */
    private Long campaignId;

    private Long beneficiaryId;

    /** The amount in paise. */
    @Column(nullable = false)
    private long amountMinor;

    @Column(nullable = false, length = 3)
    private String currency;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(nullable = false, length = 32)
    private Status status;

    /** The bank's reference of the transfer, recorded when the payout is marked as paid. */
    private String transactionReference;

    /** The administrator who asked for the payout. */
    private Long requestedBy;

    /** The second administrator, who approved it. Never the same person as the requester. */
    private Long approvedBy;

    private Instant approvedAt;

    /** The administrator who recorded the bank transfer. */
    private Long paidBy;

    private Long rejectedBy;

    private Instant rejectedAt;

    private String rejectionReason;

    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    /** When the bank transfer was recorded. */
    private Instant processedAt;

    @Version
    private long version;

    @PrePersist
    protected void onCreate() {
        if (createdAt == null) {
            createdAt = Instant.now();
        }
        if (status == null) {
            status = Status.PENDING;
        }
        if (currency == null) {
            currency = "INR";
        }
    }

    /**
     * PENDING: requested, waiting for a second administrator. APPROVED: approved, waiting
     * for the bank transfer. PROCESSED: the transfer was made and its reference recorded.
     * REJECTED: refused or withdrawn; the money is available again.
     */
    public enum Status {
        PENDING,
        APPROVED,
        PROCESSED,
        REJECTED
    }
}
