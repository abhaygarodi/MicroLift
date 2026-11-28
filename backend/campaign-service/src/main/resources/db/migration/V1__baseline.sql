-- Baseline of the campaign schema, matching the entities at the start of version 2.
-- Later changes arrive as new versioned files; this file is never edited again.
--
-- Amounts are still DOUBLE here because the code is. They move to whole paise (BIGINT)
-- together with the money-path rewrite; see docs/adr/0004.

CREATE TABLE campaigns (
    id             BIGINT       NOT NULL AUTO_INCREMENT,
    title          VARCHAR(255) NULL,
    description    TEXT         NULL,
    category       VARCHAR(32)  NULL,
    goal_amount    DOUBLE       NULL,
    raised_amount  DOUBLE       NOT NULL DEFAULT 0,
    location       VARCHAR(255) NULL,
    image_url      TEXT         NULL,
    end_date       DATE         NULL,
    status         VARCHAR(50)  NOT NULL,
    beneficiary_id BIGINT       NULL,
    created_at     DATETIME(6)  NULL,
    CONSTRAINT pk_campaigns PRIMARY KEY (id),
    CONSTRAINT ck_campaigns_category CHECK (category IN ('EDUCATION', 'MEDICAL', 'EMERGENCY', 'ENVIRONMENT')),
    CONSTRAINT ck_campaigns_status CHECK (status IN ('PENDING', 'ACTIVE', 'COMPLETED', 'REJECTED'))
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_0900_ai_ci;

CREATE INDEX ix_campaigns_status ON campaigns (status);
CREATE INDEX ix_campaigns_beneficiary ON campaigns (beneficiary_id);

CREATE TABLE documents (
    id          BIGINT        NOT NULL AUTO_INCREMENT,
    campaign_id BIGINT        NULL,
    url         VARCHAR(1024) NULL,
    type        VARCHAR(255)  NULL,
    status      VARCHAR(32)   NULL,
    CONSTRAINT pk_documents PRIMARY KEY (id),
    CONSTRAINT fk_documents_campaign FOREIGN KEY (campaign_id) REFERENCES campaigns (id),
    CONSTRAINT ck_documents_status CHECK (status IN ('PENDING', 'VERIFIED', 'REJECTED'))
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_0900_ai_ci;

CREATE INDEX ix_documents_campaign ON documents (campaign_id);
