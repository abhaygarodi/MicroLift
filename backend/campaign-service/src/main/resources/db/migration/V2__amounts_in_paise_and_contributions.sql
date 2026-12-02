-- Money becomes whole paise, and the raised total becomes a projection of donation events.

ALTER TABLE campaigns
    ADD COLUMN goal_amount_minor   BIGINT NULL,
    ADD COLUMN raised_amount_minor BIGINT NOT NULL DEFAULT 0,
    ADD COLUMN version             BIGINT NOT NULL DEFAULT 0;

UPDATE campaigns
SET goal_amount_minor   = ROUND(goal_amount * 100),
    raised_amount_minor = ROUND(COALESCE(raised_amount, 0) * 100);

ALTER TABLE campaigns
    DROP COLUMN goal_amount,
    DROP COLUMN raised_amount;

ALTER TABLE campaigns
    ADD CONSTRAINT ck_campaigns_amounts
        CHECK (raised_amount_minor >= 0 AND (goal_amount_minor IS NULL OR goal_amount_minor > 0));

-- One row per donation event applied to a campaign total. The event ID is the key, so the
-- same event delivered twice changes the total once. A refund is a second event for the
-- same donation, hence the kind.
CREATE TABLE campaign_contributions (
    event_id     VARCHAR(36) NOT NULL,
    donation_id  BIGINT      NOT NULL,
    kind         VARCHAR(16) NOT NULL,
    campaign_id  BIGINT      NOT NULL,
    amount_minor BIGINT      NOT NULL,
    applied_at   DATETIME(6) NOT NULL,
    CONSTRAINT pk_campaign_contributions PRIMARY KEY (event_id),
    CONSTRAINT uk_campaign_contributions_donation UNIQUE (donation_id, kind),
    CONSTRAINT ck_campaign_contributions_kind CHECK (kind IN ('CAPTURED', 'REFUNDED')),
    CONSTRAINT ck_campaign_contributions_amount CHECK (amount_minor > 0)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_0900_ai_ci;

CREATE INDEX ix_campaign_contributions_campaign ON campaign_contributions (campaign_id);
