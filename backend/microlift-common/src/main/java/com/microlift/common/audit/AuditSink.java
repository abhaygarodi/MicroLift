package com.microlift.common.audit;

/** Somewhere audit entries are kept: the log stream, a database table. */
public interface AuditSink {

    void write(AuditEntry entry);
}
