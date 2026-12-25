-- Where web-kit keeps the responses of @Idempotent. For MySQL, content has to be mediumtext.
CREATE TABLE IF NOT EXISTS web_kit_idempotency (
    id         varchar(255) NOT NULL PRIMARY KEY,
    content    text         NOT NULL,
    expires_at bigint       NOT NULL
);
CREATE INDEX IF NOT EXISTS web_kit_idempotency_expires_at ON web_kit_idempotency (expires_at);
