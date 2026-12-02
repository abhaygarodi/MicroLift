package com.microlift.common.audit;

import java.time.Instant;
import java.util.Set;

/**
 * One privileged action: who did what to which thing. Never put personal data, tokens or
 * document contents in {@code detail}; identifiers and outcomes only.
 */
public record AuditEntry(
        Instant occurredAt,
        Long actorId,
        Set<String> actorRoles,
        String action,
        String targetType,
        String targetId,
        String detail) {
}
