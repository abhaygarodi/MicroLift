-- Baseline of the donation schema, matching the entities at the start of version 2.
-- Later changes arrive as new versioned files; this file is never edited again.
--
-- Amounts are still DOUBLE here because the code is. They move to whole paise (BIGINT)
-- together with the money-path rewrite; see docs/adr/0004.

CREATE TABLE donations (
    id             BIGINT       NOT NULL AUTO_INCREMENT,
    amount         DOUBLE       NULL,
    donor_id       BIGINT       NULL,
    campaign_id    BIGINT       NULL,
    is_anonymous   BIT(1)       NOT NULL DEFAULT b'0',
    transaction_id VARCHAR(255) NULL,
    payment_method VARCHAR(255) NULL,
    status         VARCHAR(32)  NULL,
    donated_at     DATETIME(6)  NULL,
    CONSTRAINT pk_donations PRIMARY KEY (id),
    CONSTRAINT ck_donations_status CHECK (status IN ('PENDING', 'SUCCESS', 'FAILED'))
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_0900_ai_ci;

CREATE INDEX ix_donations_donor ON donations (donor_id);
CREATE INDEX ix_donations_campaign ON donations (campaign_id);

CREATE TABLE payouts (
    id                    BIGINT       NOT NULL AUTO_INCREMENT,
    beneficiary_id        BIGINT       NULL,
    amount                DOUBLE       NULL,
    status                VARCHAR(32)  NOT NULL,
    transaction_reference VARCHAR(255) NULL,
    created_at            DATETIME(6)  NULL,
    processed_at          DATETIME(6)  NULL,
    CONSTRAINT pk_payouts PRIMARY KEY (id),
    CONSTRAINT ck_payouts_status CHECK (status IN ('PENDING', 'APPROVED', 'PROCESSED', 'REJECTED'))
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_0900_ai_ci;

CREATE INDEX ix_payouts_beneficiary ON payouts (beneficiary_id);
CREATE INDEX ix_payouts_status ON payouts (status);
