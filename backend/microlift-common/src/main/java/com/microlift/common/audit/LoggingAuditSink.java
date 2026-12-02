package com.microlift.common.audit;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Writes every audit entry to the {@code microlift.audit} logger. Log shipping sends that
 * logger to long-term storage, so the trail exists even for services without an audit table.
 */
public class LoggingAuditSink implements AuditSink {

    private static final Logger log = LoggerFactory.getLogger("microlift.audit");

    @Override
    public void write(AuditEntry entry) {
        log.info("action={} actorId={} actorRoles={} targetType={} targetId={} detail={}",
                entry.action(), entry.actorId(), entry.actorRoles(), entry.targetType(), entry.targetId(),
                entry.detail());
    }
}
