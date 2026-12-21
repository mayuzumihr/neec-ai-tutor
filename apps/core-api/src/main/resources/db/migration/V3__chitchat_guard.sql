-- 雑談ガード: 学習者の発話の分類と、先生が学習へ戻るよう促したかどうか
ALTER TABLE conversation_turn
    -- USER のみ。LEARNING / CONSULTATION / CHITCHAT。分類に失敗したら NULL
    ADD COLUMN intent VARCHAR(16) CHECK (intent IN ('LEARNING', 'CONSULTATION', 'CHITCHAT')),
    -- ASSISTANT のみ。雑談が続いたため、学習へ戻るよう促す指示を付けて生成した
    ADD COLUMN learning_nudge BOOLEAN NOT NULL DEFAULT FALSE;
