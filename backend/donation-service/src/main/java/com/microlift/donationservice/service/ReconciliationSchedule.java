package com.microlift.donationservice.service;

import java.time.LocalDate;
import java.time.ZoneId;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Starts the reconciliation once a night, at a quiet hour in India. The run itself happens
 * on its own thread, so the events being published every second do not wait for it.
 */
@Component
public class ReconciliationSchedule {

    private final ReconciliationService reconciliation;
    private final ZoneId zone;

    public ReconciliationSchedule(ReconciliationService reconciliation,
            @Value("${microlift.reconciliation.zone:Asia/Kolkata}") String zone) {
        this.reconciliation = reconciliation;
        this.zone = ZoneId.of(zone);
    }

    @Scheduled(cron = "${microlift.reconciliation.cron:0 30 2 * * *}", zone = "${microlift.reconciliation.zone:Asia/Kolkata}")
    public void nightly() {
        reconciliation.startScheduled(LocalDate.now(zone));
    }
}
