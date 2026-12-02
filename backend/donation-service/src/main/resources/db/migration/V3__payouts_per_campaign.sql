-- Payouts: exact amounts in paise, tied to the campaign whose money is paid out, with a
-- record of who requested, approved, paid or rejected each one.

ALTER TABLE payouts
    ADD COLUMN campaign_id      BIGINT       NULL,
    ADD COLUMN amount_minor     BIGINT       NOT NULL DEFAULT 0,
    ADD COLUMN currency         VARCHAR(3)   NOT NULL DEFAULT 'INR',
    ADD COLUMN requested_by     BIGINT       NULL,
    ADD COLUMN approved_by      BIGINT       NULL,
    ADD COLUMN approved_at      DATETIME(6)  NULL,
    ADD COLUMN paid_by          BIGINT       NULL,
    ADD COLUMN rejected_by      BIGINT       NULL,
    ADD COLUMN rejected_at      DATETIME(6)  NULL,
    ADD COLUMN rejection_reason VARCHAR(255) NULL,
    ADD COLUMN version          BIGINT       NOT NULL DEFAULT 0;

-- Rows written before this migration came from the simulated transfer. They keep
-- campaign_id NULL: they belong to no campaign and count against none.
UPDATE payouts
SET amount_minor = ROUND(COALESCE(amount, 0) * 100),
    created_at   = COALESCE(created_at, NOW(6));

-- A payout of nothing was never a payout.
DELETE FROM payouts WHERE amount_minor <= 0;

ALTER TABLE payouts
    DROP COLUMN amount,
    MODIFY created_at DATETIME(6) NOT NULL;

ALTER TABLE payouts
    ADD CONSTRAINT ck_payouts_amount CHECK (amount_minor > 0),
    -- Two people: whoever approves a payout is never the one who requested it.
    ADD CONSTRAINT ck_payouts_two_people CHECK (approved_by IS NULL OR approved_by <> requested_by),
    -- A payout of a campaign's money cannot be approved or paid without an approver on record.
    ADD CONSTRAINT ck_payouts_approver CHECK (campaign_id IS NULL OR status NOT IN ('APPROVED', 'PROCESSED')
        OR (approved_by IS NOT NULL AND requested_by IS NOT NULL)),
    -- "Paid" always comes with the reference of the transfer, and a reference is used once.
    ADD CONSTRAINT ck_payouts_paid_reference CHECK (status <> 'PROCESSED' OR transaction_reference IS NOT NULL),
    ADD CONSTRAINT uk_payouts_reference UNIQUE (transaction_reference);

CREATE INDEX ix_payouts_campaign_status ON payouts (campaign_id, status);

-- One row per campaign that has had a payout requested. It holds no data: a payout
-- locks its campaign's row while it checks the money available, so two payouts of the
-- same campaign are decided one after the other and can never both spend the same money.
CREATE TABLE campaign_fund_locks (
    campaign_id BIGINT NOT NULL,
    CONSTRAINT pk_campaign_fund_locks PRIMARY KEY (campaign_id)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_0900_ai_ci;
