package com.microlift.donationservice.dto;

import com.microlift.donationservice.entity.ReconciliationFinding;
import com.microlift.donationservice.entity.ReconciliationRun;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/** What administrators see of the reconciliation. Amounts are in paise. */
public final class ReconciliationResponses {

    private ReconciliationResponses() {
    }

    /** One run. {@code discrepancies} are things that do not add up; {@code checksFailed} are comparisons not made. */
    public record Run(Long id, String trigger, LocalDate scheduledFor, Long startedBy, Instant startedAt,
            Instant finishedAt, String status, int campaignsChecked, int paymentsChecked, int discrepancies,
            int checksFailed) {

        public static Run from(ReconciliationRun run) {
            return new Run(run.getId(), run.getTriggerKind().name(), run.getScheduledFor(), run.getStartedBy(),
                    run.getStartedAt(), run.getFinishedAt(), run.getStatus().name(), run.getCampaignsChecked(),
                    run.getPaymentsChecked(), run.getDiscrepancies(), run.getChecksFailed());
        }
    }

    /** One thing a run found. {@code expectedMinor} is what the ledger says, {@code actualMinor} what was found. */
    public record Finding(String kind, Long campaignId, Long donationId, Long expectedMinor, Long actualMinor,
            String detail) {

        public static Finding from(ReconciliationFinding finding) {
            return new Finding(finding.getKind().name(), finding.getCampaignId(), finding.getDonationId(),
                    finding.getExpectedMinor(), finding.getActualMinor(), finding.getDetail());
        }
    }

    /** A run with what it found (the first 500 findings; the counts on the run are complete). */
    public record RunWithFindings(Run run, List<Finding> findings) {
    }
}
