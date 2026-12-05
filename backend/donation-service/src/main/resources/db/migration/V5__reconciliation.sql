-- The nightly reconciliation: one row per run, and one row for everything a run found
-- that does not add up. Nothing here is money; it is the record of having checked.

CREATE TABLE reconciliation_runs (
    id                BIGINT      NOT NULL AUTO_INCREMENT,
    trigger_kind      VARCHAR(16) NOT NULL,
    -- The night a scheduled run is for. Unique, so several instances of the service
    -- starting at the same minute produce one run between them.
    scheduled_for     DATE        NULL,
    started_by        BIGINT      NULL,
    started_at        DATETIME(6) NOT NULL,
    finished_at       DATETIME(6) NULL,
    status            VARCHAR(16) NOT NULL,
    campaigns_checked INT         NOT NULL DEFAULT 0,
    payments_checked  INT         NOT NULL DEFAULT 0,
    discrepancies     INT         NOT NULL DEFAULT 0,
    checks_failed     INT         NOT NULL DEFAULT 0,
    CONSTRAINT pk_reconciliation_runs PRIMARY KEY (id),
    CONSTRAINT uk_reconciliation_runs_night UNIQUE (scheduled_for),
    CONSTRAINT ck_reconciliation_runs_trigger CHECK (trigger_kind IN ('SCHEDULED', 'MANUAL')),
    CONSTRAINT ck_reconciliation_runs_status CHECK (status IN ('RUNNING', 'OK', 'DISCREPANCIES', 'INCOMPLETE'))
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE reconciliation_findings (
    id             BIGINT       NOT NULL AUTO_INCREMENT,
    run_id         BIGINT       NOT NULL,
    kind           VARCHAR(32)  NOT NULL,
    campaign_id    BIGINT       NULL,
    donation_id    BIGINT       NULL,
    -- What the ledger says the amount should be, and what was found instead, in paise.
    expected_minor BIGINT       NULL,
    actual_minor   BIGINT       NULL,
    detail         VARCHAR(500) NOT NULL,
    CONSTRAINT pk_reconciliation_findings PRIMARY KEY (id),
    CONSTRAINT fk_reconciliation_findings_run FOREIGN KEY (run_id) REFERENCES reconciliation_runs (id),
    CONSTRAINT ck_reconciliation_findings_kind CHECK (kind IN ('TOTAL_MISMATCH', 'CAMPAIGN_UNKNOWN',
        'EVENTS_NOT_SENT', 'PAYOUTS_EXCEED_FUNDS', 'PROVIDER_MISMATCH', 'CHECK_FAILED'))
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_0900_ai_ci;

CREATE INDEX ix_reconciliation_findings_run ON reconciliation_findings (run_id);

-- The nightly comparison with the provider reads donations captured in the last two days.
CREATE INDEX ix_donations_status_captured ON donations (status, captured_at);
