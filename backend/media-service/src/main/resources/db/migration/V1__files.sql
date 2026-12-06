-- What the media service knows about each uploaded file. The bytes live in object storage;
-- this table says whose file it is, what it is for and where it is kept.

CREATE TABLE files (
    -- A random UUID. It is the only name a file has outside this service, so it cannot be guessed.
    id           VARCHAR(36)  NOT NULL,
    owner_id     BIGINT       NOT NULL,
    purpose      VARCHAR(32)  NOT NULL,
    status       VARCHAR(16)  NOT NULL,
    content_type VARCHAR(100) NOT NULL,
    size_bytes   BIGINT       NOT NULL,
    -- The object's key inside the bucket for its purpose. Never a URL.
    object_key   VARCHAR(200) NOT NULL,
    created_at   DATETIME(6)  NOT NULL,
    completed_at DATETIME(6)  NULL,
    CONSTRAINT pk_files PRIMARY KEY (id),
    CONSTRAINT uk_files_object_key UNIQUE (object_key),
    CONSTRAINT ck_files_purpose CHECK (purpose IN ('CAMPAIGN_IMAGE', 'KYC_DOCUMENT', 'CAMPAIGN_DOCUMENT')),
    CONSTRAINT ck_files_status CHECK (status IN ('PENDING', 'READY')),
    CONSTRAINT ck_files_size CHECK (size_bytes > 0)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_0900_ai_ci;

CREATE INDEX ix_files_owner ON files (owner_id);
CREATE INDEX ix_files_status_created ON files (status, created_at);

-- Every time a link to a private document is handed out: who asked, and for which file.
-- Rows are only ever added.
CREATE TABLE file_access_log (
    id          BIGINT       NOT NULL AUTO_INCREMENT,
    file_id     VARCHAR(36)  NOT NULL,
    actor_id    BIGINT       NOT NULL,
    actor_roles VARCHAR(100) NULL,
    accessed_at DATETIME(6)  NOT NULL,
    CONSTRAINT pk_file_access_log PRIMARY KEY (id)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_0900_ai_ci;

CREATE INDEX ix_file_access_log_file ON file_access_log (file_id, accessed_at);
