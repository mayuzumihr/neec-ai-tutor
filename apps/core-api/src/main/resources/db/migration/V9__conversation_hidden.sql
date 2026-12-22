-- 学習者が履歴から消した単元の学習。成績とその根拠なので行は残し、学習者の画面にだけ出さない
-- （ただの会話は行ごと消す）
ALTER TABLE conversation
    ADD COLUMN hidden_at TIMESTAMPTZ;
