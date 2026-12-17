-- src/main/resources/db/migration/V1__init.sql に置く
CREATE EXTENSION IF NOT EXISTS vector;

CREATE TABLE app_user (
    id            BIGSERIAL PRIMARY KEY,
    google_sub    VARCHAR(255) NOT NULL UNIQUE,  -- IdP の不変 ID（メールは変わり得る）
    email         VARCHAR(320) NOT NULL,
    display_name  VARCHAR(255),
    role          VARCHAR(32)  NOT NULL DEFAULT 'LEARNER',
    created_at    TIMESTAMPTZ  NOT NULL DEFAULT now(),
    last_login_at TIMESTAMPTZ
);
