-- 先生の返答が参照した資料の箇所（出典）。返答中の [1] [2] の番号が rank
-- 資料を消しても「どの資料のどこを根拠にしたか」が残るよう、ファイル名・ページ・抜粋を写しておく
CREATE TABLE conversation_turn_source (
    id           BIGSERIAL PRIMARY KEY,
    turn_id      BIGINT        NOT NULL REFERENCES conversation_turn (id) ON DELETE CASCADE,
    rank         INTEGER       NOT NULL,
    chunk_id     BIGINT        REFERENCES material_chunk (id) ON DELETE SET NULL,
    material_id  BIGINT        REFERENCES material (id) ON DELETE SET NULL,
    filename     VARCHAR(255)  NOT NULL,
    page_number  INTEGER,
    score        DOUBLE PRECISION NOT NULL,   -- 検索時のコサイン類似度
    excerpt      TEXT          NOT NULL,
    UNIQUE (turn_id, rank)
);
