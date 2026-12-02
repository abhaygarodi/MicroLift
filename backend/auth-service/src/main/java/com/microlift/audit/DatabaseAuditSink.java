package com.microlift.audit;

import com.microlift.common.audit.AuditEntry;
import com.microlift.common.audit.AuditSink;
import com.microlift.entity.AuditEvent;
import com.microlift.repository.AuditEventRepository;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Keeps the audit trail of this service in its own database, next to the log stream. The
 * write joins the transaction of the action being recorded: if either fails, both do.
 */
@Component
public class DatabaseAuditSink implements AuditSink {

    private static final int MAX_DETAIL = 500;

    private final AuditEventRepository repository;

    public DatabaseAuditSink(AuditEventRepository repository) {
        this.repository = repository;
    }

    @Override
    @Transactional(propagation = Propagation.REQUIRED)
    public void write(AuditEntry entry) {
        String roles = entry.actorRoles() == null ? null : String.join(",", entry.actorRoles().stream().sorted().toList());
        String detail = entry.detail() != null && entry.detail().length() > MAX_DETAIL
                ? entry.detail().substring(0, MAX_DETAIL) : entry.detail();
        repository.save(new AuditEvent(entry.occurredAt(), entry.actorId(), roles, entry.action(), entry.targetType(),
                entry.targetId(), detail));
    }
}
