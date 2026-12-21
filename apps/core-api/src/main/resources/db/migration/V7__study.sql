-- フェーズ 3: 単元の学習フロー（提示 → 座学 → 演習 → 確認）と評価

-- 評価基準（ルーブリック）。学習者 × 単元ごとに版を持つ。学習を始める時点で確定し、採点はその版で行う
CREATE TABLE rubric (
    id          BIGSERIAL PRIMARY KEY,
    user_id     BIGINT        NOT NULL REFERENCES app_user (id),
    unit_id     BIGINT        REFERENCES unit (id) ON DELETE SET NULL,  -- 単元構成を作り直すと NULL（中身は criteria に残る）
    version     INTEGER       NOT NULL,
    unit_title  VARCHAR(255)  NOT NULL,
    criteria    JSONB         NOT NULL,   -- [{id, objective, levels: [{level, description}]}]
    max_level   INTEGER       NOT NULL,
    model       VARCHAR(128)  NOT NULL,   -- 作成したモデル
    created_at  TIMESTAMPTZ   NOT NULL DEFAULT now()
);
CREATE UNIQUE INDEX rubric_user_unit_version_idx ON rubric (user_id, unit_id, version) WHERE unit_id IS NOT NULL;

-- 単元の学習としての会話。unit_snapshot は開始時点の単元（題名・概要・学習目標・範囲）の写し
ALTER TABLE conversation
    ADD COLUMN unit_id       BIGINT REFERENCES unit (id) ON DELETE SET NULL,
    ADD COLUMN unit_snapshot JSONB,
    ADD COLUMN rubric_id     BIGINT REFERENCES rubric (id),
    ADD COLUMN stage         VARCHAR(16) CHECK (stage IN ('PRESENT', 'LECTURE', 'EXERCISE', 'CHECK', 'DONE'));

-- 発話がどの段階で行われたか（評価で確認の段階の回答を重視するため）
ALTER TABLE conversation_turn
    ADD COLUMN stage VARCHAR(16);

-- 評価。何を基準に（rubric_id・版）、どの回答から（evidence_turn_ids）、なぜ（reason）を残す
CREATE TABLE evaluation (
    id                 BIGSERIAL PRIMARY KEY,
    conversation_id    BIGINT        NOT NULL REFERENCES conversation (id) ON DELETE CASCADE,
    rubric_id          BIGINT        NOT NULL REFERENCES rubric (id),
    rubric_version     INTEGER       NOT NULL,
    model              VARCHAR(128)  NOT NULL,
    feedback           TEXT          NOT NULL,
    feedback_turn_ids  JSONB         NOT NULL,  -- フィードバックに反映した相談（intent = CONSULTATION）の発話
    input_tokens       INTEGER,
    output_tokens      INTEGER,
    created_at         TIMESTAMPTZ   NOT NULL DEFAULT now()
);
CREATE INDEX evaluation_conversation_idx ON evaluation (conversation_id, id);

CREATE TABLE evaluation_item (
    id                 BIGSERIAL PRIMARY KEY,
    evaluation_id      BIGINT        NOT NULL REFERENCES evaluation (id) ON DELETE CASCADE,
    criterion_id       VARCHAR(32)   NOT NULL,
    objective          TEXT          NOT NULL,
    level              INTEGER,                 -- NULL = 根拠となる回答がなく評価できない
    max_level          INTEGER       NOT NULL,
    reason             TEXT          NOT NULL,
    evidence_turn_ids  JSONB         NOT NULL   -- 根拠にした学習者の発話（conversation_turn.id）
);
CREATE INDEX evaluation_item_evaluation_idx ON evaluation_item (evaluation_id, id);
