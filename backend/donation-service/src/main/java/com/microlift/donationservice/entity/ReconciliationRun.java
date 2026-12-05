package com.microlift.donationservice.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.time.LocalDate;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** One run of the reconciliation: when it ran, who or what started it, and how it ended. */
@Entity
@Table(name = "reconciliation_runs")
@Getter
@Setter
@NoArgsConstructor
public class ReconciliationRun {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(nullable = false, updatable = false, length = 16)
    private Trigger triggerKind;

    /** The night a scheduled run is for; empty for a run an administrator started. */
    @Column(updatable = false)
    private LocalDate scheduledFor;

    /** The administrator who started it; empty for a scheduled run. */
    @Column(updatable = false)
    private Long startedBy;

    @Column(nullable = false, updatable = false)
    private Instant startedAt;

    private Instant finishedAt;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(nullable = false, length = 16)
    private Status status;

    @Column(nullable = false)
    private int campaignsChecked;

    @Column(nullable = false)
    private int paymentsChecked;

    /** Things that do not add up. */
    @Column(nullable = false)
    private int discrepancies;

    /** Comparisons that could not be made, for example because another service did not answer. */
    @Column(nullable = false)
    private int checksFailed;

    public ReconciliationRun(Trigger triggerKind, LocalDate scheduledFor, Long startedBy, Instant startedAt) {
        this.triggerKind = triggerKind;
        this.scheduledFor = scheduledFor;
        this.startedBy = startedBy;
        this.startedAt = startedAt;
        this.status = Status.RUNNING;
    }

    /** What started a run. */
    public enum Trigger {
        SCHEDULED,
        MANUAL
    }

    /**
     * RUNNING: not finished. OK: everything was compared and everything adds up.
     * DISCREPANCIES: something does not add up. INCOMPLETE: nothing wrong was found, but
     * part of the comparison could not be made.
     */
    public enum Status {
        RUNNING,
        OK,
        DISCREPANCIES,
        INCOMPLETE
    }
}
