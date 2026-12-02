package com.microlift.common.audit;

import static org.assertj.core.api.Assertions.assertThat;

import com.microlift.common.security.CurrentUser;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class AuditLogTest {

    @Test
    void anEntrySaysWhoDidWhatToWhichThingAndReachesEverySink() {
        List<AuditEntry> first = new ArrayList<>();
        List<AuditEntry> second = new ArrayList<>();
        AuditLog audit = new AuditLog(List.of(first::add, second::add, new LoggingAuditSink()));

        audit.record(new CurrentUser(9, Set.of("ADMIN"), "VERIFIED"), "CAMPAIGN_STATUS_CHANGED", "CAMPAIGN", 42L, "ACTIVE");

        assertThat(first).singleElement().satisfies(entry -> {
            assertThat(entry.actorId()).isEqualTo(9L);
            assertThat(entry.actorRoles()).containsExactly("ADMIN");
            assertThat(entry.action()).isEqualTo("CAMPAIGN_STATUS_CHANGED");
            assertThat(entry.targetType()).isEqualTo("CAMPAIGN");
            assertThat(entry.targetId()).isEqualTo("42");
            assertThat(entry.detail()).isEqualTo("ACTIVE");
            assertThat(entry.occurredAt()).isNotNull();
        });
        assertThat(second).isEqualTo(first);
    }

    @Test
    void aMissingTargetIsRecordedAsSuch() {
        List<AuditEntry> entries = new ArrayList<>();

        new AuditLog(List.of(entries::add)).record(new CurrentUser(9, Set.of("ADMIN"), null), "PAYOUTS_LISTED", "PAYOUT",
                null, null);

        assertThat(entries).singleElement().satisfies(entry -> assertThat(entry.targetId()).isNull());
    }
}
