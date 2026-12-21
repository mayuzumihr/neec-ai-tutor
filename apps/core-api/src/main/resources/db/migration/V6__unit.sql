-- 資料から自動生成した単元構成。学習目標（objectives）はフェーズ 3 で評価基準（ルーブリック）の元にする
CREATE TABLE unit (
    id           BIGSERIAL PRIMARY KEY,
    material_id  BIGINT        NOT NULL REFERENCES material (id) ON DELETE CASCADE,
    position     INTEGER       NOT NULL,          -- 学ぶ順番（1 始まり）
    title        VARCHAR(255)  NOT NULL,
    summary      TEXT          NOT NULL,
    objectives   JSONB         NOT NULL,          -- 学習目標の配列（文字列）
    chunk_from   INTEGER       NOT NULL,          -- この単元が扱う material_chunk.chunk_index の範囲
    chunk_to     INTEGER       NOT NULL,
    page_from    INTEGER,                         -- PDF のページ範囲（PDF 以外は NULL）
    page_to      INTEGER,
    model        VARCHAR(128)  NOT NULL,          -- 生成したモデル
    created_at   TIMESTAMPTZ   NOT NULL DEFAULT now(),
    UNIQUE (material_id, position)
);
