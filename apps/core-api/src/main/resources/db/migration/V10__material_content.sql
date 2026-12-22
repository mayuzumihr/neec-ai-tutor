-- 資料の中身（分割した本文と埋め込み）を、誰の資料か（material）から分ける。
-- 同じファイルなら、何人が登録しても処理は 1 回で済む。原本・ファイル名・単元は material ごとに持つ
CREATE TABLE material_content (
    id          BIGSERIAL PRIMARY KEY,
    sha256      CHAR(64)      NOT NULL,
    -- 処理のしかた（版・PDF かどうか・埋め込みモデル）。違えば結果も違うので共用しない
    recipe      VARCHAR(160)  NOT NULL,
    status      VARCHAR(16)   NOT NULL CHECK (status IN ('PROCESSING', 'READY')),   -- 失敗したら行を消す
    claim       UUID,                             -- 処理中の担当。引き継がれた古い担当の書き込みを防ぐ
    claimed_at  TIMESTAMPTZ   NOT NULL DEFAULT now(),
    page_count  INTEGER,
    chunk_count INTEGER,
    created_at  TIMESTAMPTZ   NOT NULL DEFAULT now(),
    UNIQUE (sha256, recipe)
);

ALTER TABLE material ADD COLUMN content_id BIGINT REFERENCES material_content (id);
CREATE INDEX material_content_idx ON material (content_id);

-- 既存の資料をまとめる。本文の分割が完全に同じものだけを 1 つにする（単元はチャンクの番号で範囲を持つため）
CREATE TEMP TABLE merge_map ON COMMIT DROP AS
WITH d AS (
    SELECT m.id AS material_id, m.sha256, m.page_count,
           min(c.embedding_model) AS model, count(*)::int AS chunks,
           md5(string_agg(c.chunk_index || ':' || coalesce(c.page_number, 0) || ':' || md5(c.content), ',' ORDER BY c.chunk_index)) AS digest
    FROM material m JOIN material_chunk c ON c.material_id = m.id
    WHERE m.status = 'READY'
    GROUP BY m.id
), r AS (
    SELECT d.*, 'v1|' || CASE WHEN page_count IS NULL THEN 'text' ELSE 'pdf' END || '|' || model AS recipe FROM d
)
SELECT r.*,
       min(material_id) OVER (PARTITION BY sha256, recipe, digest) AS keep_id,
       min(material_id) OVER (PARTITION BY sha256, recipe) AS first_id
FROM r;

INSERT INTO material_content (sha256, recipe, status, page_count, chunk_count)
SELECT sha256, CASE WHEN keep_id = first_id THEN recipe ELSE 'legacy-' || keep_id || '|' || recipe END,
       'READY', page_count, chunks
FROM merge_map WHERE material_id = keep_id;

UPDATE material m SET content_id = mc.id
FROM merge_map g JOIN material_content mc ON mc.sha256 = g.sha256
     AND mc.recipe = CASE WHEN g.keep_id = g.first_id THEN g.recipe ELSE 'legacy-' || g.keep_id || '|' || g.recipe END
WHERE m.id = g.material_id;

-- 出典の参照先を、残すチャンクへ付け替える
UPDATE conversation_turn_source s SET chunk_id = kept.id
FROM material_chunk old
     JOIN merge_map g ON g.material_id = old.material_id AND g.material_id <> g.keep_id
     JOIN material_chunk kept ON kept.material_id = g.keep_id AND kept.chunk_index = old.chunk_index
WHERE s.chunk_id = old.id;

-- 残すもの以外（重複と、取り込みに失敗した資料の残り）を消す
DELETE FROM material_chunk c
WHERE NOT EXISTS (SELECT 1 FROM merge_map g WHERE g.keep_id = c.material_id);

ALTER TABLE material_chunk ADD COLUMN content_id BIGINT REFERENCES material_content (id) ON DELETE CASCADE;
UPDATE material_chunk c SET content_id = m.content_id FROM material m WHERE m.id = c.material_id;
ALTER TABLE material_chunk ALTER COLUMN content_id SET NOT NULL;
ALTER TABLE material_chunk DROP COLUMN material_id;   -- UNIQUE (material_id, chunk_index) も消える
ALTER TABLE material_chunk ADD CONSTRAINT material_chunk_content_index_key UNIQUE (content_id, chunk_index);

-- 単元構成を最初に作っている人の印。同じ資料・同じ名前なら、ほかの人は待って結果を写す
CREATE TABLE unit_plan_claim (
    content_id BIGINT        NOT NULL REFERENCES material_content (id) ON DELETE CASCADE,
    filename   VARCHAR(255)  NOT NULL,
    claim      UUID          NOT NULL,
    claimed_at TIMESTAMPTZ   NOT NULL DEFAULT now(),
    PRIMARY KEY (content_id, filename)
);
