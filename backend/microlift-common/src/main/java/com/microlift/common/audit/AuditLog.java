package com.microlift.common.audit;

import com.microlift.common.security.CurrentUser;
import java.time.Clock;
import java.util.List;

/**
 * Records privileged actions: approvals, deletions, payouts, access to identity documents.
 * Call it once the action has been decided, in the same transaction where there is one, so
 * an action and its record succeed or fail together.
 */
public class AuditLog {

    private final List<AuditSink> sinks;
    private final Clock clock;

    public AuditLog(List<AuditSink> sinks) {
        this(sinks, Clock.systemUTC());
    }

    AuditLog(List<AuditSink> sinks, Clock clock) {
        this.sinks = List.copyOf(sinks);
        this.clock = clock;
    }

    /**
     * @param action     what happened, as a stable upper-case name such as {@code CAMPAIGN_STATUS_CHANGED}
     * @param targetType the kind of thing acted on, such as {@code CAMPAIGN}
     * @param targetId   its identifier
     * @param detail     the outcome in a few words (for example the new status); no personal data
     */
    public void record(CurrentUser actor, String action, String targetType, Object targetId, String detail) {
        AuditEntry entry = new AuditEntry(clock.instant(), actor.id(), actor.roles(), action, targetType,
                targetId == null ? null : String.valueOf(targetId), detail);
        for (AuditSink sink : sinks) {
            sink.write(entry);
        }
    }
}
