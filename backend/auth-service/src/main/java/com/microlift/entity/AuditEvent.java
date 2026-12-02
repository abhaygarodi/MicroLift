package com.microlift.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** One administrator action. Rows are written once and never changed. */
@Entity
@Table(name = "audit_events")
@Getter
@NoArgsConstructor
public class AuditEvent {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, updatable = false)
    private Instant occurredAt;

    @Column(updatable = false)
    private Long actorId;

    @Column(updatable = false, length = 100)
    private String actorRoles;

    @Column(nullable = false, updatable = false, length = 64)
    private String action;

    @Column(updatable = false, length = 64)
    private String targetType;

    @Column(updatable = false, length = 100)
    private String targetId;

    @Column(updatable = false, length = 500)
    private String detail;

    public AuditEvent(Instant occurredAt, Long actorId, String actorRoles, String action, String targetType,
            String targetId, String detail) {
        this.occurredAt = occurredAt;
        this.actorId = actorId;
        this.actorRoles = actorRoles;
        this.action = action;
        this.targetType = targetType;
        this.targetId = targetId;
        this.detail = detail;
    }
}
