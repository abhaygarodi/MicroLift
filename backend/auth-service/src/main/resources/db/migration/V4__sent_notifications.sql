-- Emails sent because of an event from another service (a donation was received). The
-- broker may deliver the same event more than once; the primary key makes sure each
-- person is written to once per event.
CREATE TABLE sent_notifications (
    event_id VARCHAR(36) NOT NULL,
    kind     VARCHAR(40) NOT NULL,
    sent_at  DATETIME(6) NOT NULL,
    CONSTRAINT pk_sent_notifications PRIMARY KEY (event_id, kind)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_0900_ai_ci;

CREATE INDEX ix_sent_notifications_sent_at ON sent_notifications (sent_at);
