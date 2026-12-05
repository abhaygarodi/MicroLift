package com.microlift.donationservice.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** One thing a reconciliation run found, or one comparison it could not make. */
@Entity
@Table(name = "reconciliation_findings")
@Getter
@NoArgsConstructor
public class ReconciliationFinding {

    /** The longest explanation that is stored. */
    public static final int MAX_DETAIL = 500;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, updatable = false)
    private Long runId;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(nullable = false, updatable = false, length = 32)
    private Kind kind;

    @Column(updatable = false)
    private Long campaignId;

    @Column(updatable = false)
    private Long donationId;

    /** What the ledger says the amount should be, in paise, where the finding is about an amount. */
    @Column(updatable = false)
    private Long expectedMinor;

    /** What was found instead, in paise. */
    @Column(updatable = false)
    private Long actualMinor;

    @Column(nullable = false, updatable = false, length = MAX_DETAIL)
    private String detail;

    public ReconciliationFinding(Kind kind, Long campaignId, Long donationId, Long expectedMinor, Long actualMinor,
            String detail) {
        this.kind = kind;
        this.campaignId = campaignId;
        this.donationId = donationId;
        this.expectedMinor = expectedMinor;
        this.actualMinor = actualMinor;
        this.detail = detail.length() <= MAX_DETAIL ? detail : detail.substring(0, MAX_DETAIL);
    }

    /** Attaches the finding to its run; done once, when the run is stored. */
    public ReconciliationFinding in(Long run) {
        this.runId = run;
        return this;
    }

    /** What kind of finding it is. Every kind but CHECK_FAILED means the books do not add up. */
    public enum Kind {
        /** A campaign shows a different total than the ledger holds for it. */
        TOTAL_MISMATCH,
        /** The ledger holds donations for a campaign the campaign service does not have. */
        CAMPAIGN_UNKNOWN,
        /** Events have been waiting to be sent for a long time. */
        EVENTS_NOT_SENT,
        /** Payouts paid or waiting add up to more than the campaign has. */
        PAYOUTS_EXCEED_FUNDS,
        /** The payment provider says something else about a payment than the ledger does. */
        PROVIDER_MISMATCH,
        /** A comparison could not be made. Nothing is known to be wrong, and nothing is known to be right. */
        CHECK_FAILED;

        public boolean isDiscrepancy() {
            return this != CHECK_FAILED;
        }
    }
}
