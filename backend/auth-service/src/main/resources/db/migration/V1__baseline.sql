-- Baseline of the auth schema, matching the entities at the start of version 2.
-- Later changes arrive as new versioned files; this file is never edited again.

CREATE TABLE users (
    id               BIGINT       NOT NULL AUTO_INCREMENT,
    full_name        VARCHAR(255) NULL,
    email            VARCHAR(255) NOT NULL,
    password         VARCHAR(255) NOT NULL,
    phone_number     VARCHAR(255) NULL,
    role             VARCHAR(32)  NOT NULL,
    is_verified      BIT(1)       NOT NULL DEFAULT b'0',
    kyc_document_url VARCHAR(1024) NULL,
    kyc_status       VARCHAR(255) NULL,
    created_at       DATETIME(6)  NULL,
    CONSTRAINT pk_users PRIMARY KEY (id),
    CONSTRAINT uk_users_email UNIQUE (email),
    CONSTRAINT ck_users_role CHECK (role IN ('DONOR', 'BENEFICIARY', 'ADMIN'))
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_0900_ai_ci;

CREATE INDEX ix_users_role ON users (role);
