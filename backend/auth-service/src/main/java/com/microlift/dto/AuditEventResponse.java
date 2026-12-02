package com.microlift.dto;

import com.microlift.entity.AuditEvent;
import java.time.Instant;

public record AuditEventResponse(
        Long id,
        Instant occurredAt,
        Long actorId,
        String actorRoles,
        String action,
        String targetType,
        String targetId,
        String detail) {

    public static AuditEventResponse from(AuditEvent event) {
        return new AuditEventResponse(event.getId(), event.getOccurredAt(), event.getActorId(), event.getActorRoles(),
                event.getAction(), event.getTargetType(), event.getTargetId(), event.getDetail());
    }
}
