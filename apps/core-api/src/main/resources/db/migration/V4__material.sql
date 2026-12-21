-- 学習者がアップロードした資料（RAG の元データ）
CREATE TABLE material (
    id           BIGSERIAL PRIMARY KEY,
    user_id      BIGINT        NOT NULL REFERENCES app_user (id),
    filename     VARCHAR(255)  NOT NULL,
    content_type VARCHAR(128),
    size_bytes   BIGINT        NOT NULL,
    sha256       CHAR(64)      NOT NULL,          -- 同じ資料の二重登録を避ける
    storage_uri  TEXT          NOT NULL,          -- 原本の場所（gs://... または file:...）
    -- PROCESSING: 取り込み中 / READY: 検索可能 / FAILED: 失敗（error に理由）
    status       VARCHAR(16)   NOT NULL CHECK (status IN ('PROCESSING', 'READY', 'FAILED')),
    error        TEXT,
    page_count   INTEGER,                         -- PDF のページ数（PDF 以外は NULL）
    chunk_count  INTEGER,
    created_at   TIMESTAMPTZ   NOT NULL DEFAULT now(),
    updated_at   TIMESTAMPTZ   NOT NULL DEFAULT now(),
    UNIQUE (user_id, sha256)
);
CREATE INDEX material_user_idx ON material (user_id, created_at DESC);

-- 資料を分割したチャンクと埋め込み（JPA ではなく JdbcTemplate で扱う）
CREATE TABLE material_chunk (
    id              BIGSERIAL PRIMARY KEY,
    material_id     BIGINT       NOT NULL REFERENCES material (id) ON DELETE CASCADE,
    chunk_index     INTEGER      NOT NULL,
    page_number     INTEGER,                      -- 出典表示用（PDF のページ。PDF 以外は NULL）
    content         TEXT         NOT NULL,
    embedding       vector(768)  NOT NULL,
    embedding_model VARCHAR(64)  NOT NULL,        -- モデルを変えたら埋め直す
    UNIQUE (material_id, chunk_index)
);
CREATE INDEX material_chunk_embedding_idx ON material_chunk USING hnsw (embedding vector_cosine_ops);
