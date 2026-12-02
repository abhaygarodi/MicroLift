-- Email verification, password reset and the administrator audit trail.

-- When the user proved they own the email address. NULL means not yet.
ALTER TABLE users
    ADD COLUMN email_verified_at DATETIME(6) NULL;

-- Single-use tokens sent by email. Only a SHA-256 hash is stored, as for refresh tokens.
CREATE TABLE user_tokens (
    id         BIGINT      NOT NULL AUTO_INCREMENT,
    user_id    BIGINT      NOT NULL,
    purpose    VARCHAR(32) NOT NULL,
    token_hash VARCHAR(64) NOT NULL,
    created_at DATETIME(6) NOT NULL,
    expires_at DATETIME(6) NOT NULL,
    used_at    DATETIME(6) NULL,
    CONSTRAINT pk_user_tokens PRIMARY KEY (id),
    CONSTRAINT uk_user_tokens_hash UNIQUE (token_hash),
    CONSTRAINT fk_user_tokens_user FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE,
    CONSTRAINT ck_user_tokens_purpose CHECK (purpose IN ('EMAIL_VERIFICATION', 'PASSWORD_RESET'))
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_0900_ai_ci;

CREATE INDEX ix_user_tokens_user_purpose ON user_tokens (user_id, purpose, created_at);
CREATE INDEX ix_user_tokens_expires ON user_tokens (expires_at);

-- What administrators did. Rows are only ever inserted. The actor is kept as a plain number,
-- not a foreign key, so the trail survives the deletion of the account that acted.
CREATE TABLE audit_events (
    id          BIGINT       NOT NULL AUTO_INCREMENT,
    occurred_at DATETIME(6)  NOT NULL,
    actor_id    BIGINT       NULL,
    actor_roles VARCHAR(100) NULL,
    action      VARCHAR(64)  NOT NULL,
    target_type VARCHAR(64)  NULL,
    target_id   VARCHAR(100) NULL,
    detail      VARCHAR(500) NULL,
    CONSTRAINT pk_audit_events PRIMARY KEY (id)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_0900_ai_ci;

CREATE INDEX ix_audit_events_occurred ON audit_events (occurred_at);
CREATE INDEX ix_audit_events_actor ON audit_events (actor_id, occurred_at);
CREATE INDEX ix_audit_events_target ON audit_events (target_type, target_id);
