-- 先生役との会話。conversation_turn.id は後で評価の根拠（turn_id）として参照する
CREATE TABLE conversation (
    id          BIGSERIAL PRIMARY KEY,
    user_id     BIGINT       NOT NULL REFERENCES app_user (id),
    title       VARCHAR(255),
    created_at  TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at  TIMESTAMPTZ  NOT NULL DEFAULT now()
);
CREATE INDEX conversation_user_updated_idx ON conversation (user_id, updated_at DESC);

CREATE TABLE conversation_turn (
    id               BIGSERIAL PRIMARY KEY,
    conversation_id  BIGINT       NOT NULL REFERENCES conversation (id) ON DELETE CASCADE,
    role             VARCHAR(16)  NOT NULL CHECK (role IN ('USER', 'ASSISTANT')),
    content          TEXT         NOT NULL,
    -- COMPLETED: 正常終了 / INTERRUPTED: 生成途中で切断・失敗（content は途中まで）
    status           VARCHAR(16)  NOT NULL DEFAULT 'COMPLETED' CHECK (status IN ('COMPLETED', 'INTERRUPTED')),
    model            VARCHAR(128),           -- ASSISTANT のみ
    input_tokens     INTEGER,
    output_tokens    INTEGER,                -- 思考トークンを含む（= 合計 - 入力。課金対象の出力量）
    created_at       TIMESTAMPTZ  NOT NULL DEFAULT now()
);
CREATE INDEX conversation_turn_conversation_idx ON conversation_turn (conversation_id, id);
