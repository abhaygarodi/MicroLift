-- The donation ledger: exact amounts in paise, the payment gateway's references, and the
-- states a payment really goes through. Plus the outbox that tells other services, and
-- the record of gateway notifications already handled.

ALTER TABLE donations
    ADD COLUMN amount_minor       BIGINT       NOT NULL DEFAULT 0,
    ADD COLUMN currency           VARCHAR(3)   NOT NULL DEFAULT 'INR',
    ADD COLUMN gateway            VARCHAR(20)  NULL,
    ADD COLUMN gateway_order_id   VARCHAR(64)  NULL,
    ADD COLUMN gateway_payment_id VARCHAR(64)  NULL,
    ADD COLUMN fee_minor          BIGINT       NOT NULL DEFAULT 0,
    ADD COLUMN tax_minor          BIGINT       NOT NULL DEFAULT 0,
    ADD COLUMN idempotency_key    VARCHAR(80)  NULL,
    ADD COLUMN created_at         DATETIME(6)  NULL,
    ADD COLUMN captured_at        DATETIME(6)  NULL,
    ADD COLUMN failure_reason     VARCHAR(255) NULL,
    ADD COLUMN version            BIGINT       NOT NULL DEFAULT 0;

-- Rows written before this migration came from the mock payment step.
UPDATE donations
SET amount_minor = ROUND(COALESCE(amount, 0) * 100),
    created_at   = COALESCE(donated_at, NOW(6)),
    captured_at  = CASE WHEN status = 'SUCCESS' THEN COALESCE(donated_at, NOW(6)) END,
    gateway      = 'LEGACY';

ALTER TABLE donations
    DROP CHECK ck_donations_status;

UPDATE donations SET status = 'CAPTURED' WHERE status = 'SUCCESS';
UPDATE donations SET status = 'FAILED' WHERE status IS NULL;

ALTER TABLE donations
    MODIFY status VARCHAR(32) NOT NULL,
    MODIFY created_at DATETIME(6) NOT NULL,
    MODIFY donor_id BIGINT NOT NULL,
    MODIFY campaign_id BIGINT NOT NULL,
    DROP COLUMN amount,
    DROP COLUMN transaction_id,
    DROP COLUMN donated_at;

ALTER TABLE donations
    ADD CONSTRAINT ck_donations_status CHECK (status IN ('PENDING', 'CAPTURED', 'FAILED', 'REFUNDED')),
    ADD CONSTRAINT ck_donations_amount CHECK (amount_minor > 0),
    -- One row per gateway order and per gateway payment: a payment can never be counted twice.
    ADD CONSTRAINT uk_donations_gateway_order UNIQUE (gateway_order_id),
    ADD CONSTRAINT uk_donations_gateway_payment UNIQUE (gateway_payment_id),
    -- A donor retrying the same request gets the same donation back.
    ADD CONSTRAINT uk_donations_idempotency UNIQUE (donor_id, idempotency_key);

CREATE INDEX ix_donations_status_created ON donations (status, created_at);

-- Events waiting to be published to the broker. A row is written in the same transaction
-- as the change it describes, so a change and its announcement cannot come apart.
CREATE TABLE outbox_events (
    id           BIGINT       NOT NULL AUTO_INCREMENT,
    event_id     VARCHAR(36)  NOT NULL,
    routing_key  VARCHAR(100) NOT NULL,
    payload      TEXT         NOT NULL,
    created_at   DATETIME(6)  NOT NULL,
    published_at DATETIME(6)  NULL,
    CONSTRAINT pk_outbox_events PRIMARY KEY (id),
    CONSTRAINT uk_outbox_events_event UNIQUE (event_id)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_0900_ai_ci;

CREATE INDEX ix_outbox_events_unpublished ON outbox_events (published_at, id);

-- Notifications from the payment gateway that were already handled. The gateway may send
-- the same one several times; the unique key makes the repeats harmless.
CREATE TABLE payment_events (
    id                BIGINT       NOT NULL AUTO_INCREMENT,
    provider          VARCHAR(20)  NOT NULL,
    provider_event_id VARCHAR(100) NOT NULL,
    event_type        VARCHAR(64)  NOT NULL,
    received_at       DATETIME(6)  NOT NULL,
    CONSTRAINT pk_payment_events PRIMARY KEY (id),
    CONSTRAINT uk_payment_events_provider_event UNIQUE (provider, provider_event_id)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_0900_ai_ci;
