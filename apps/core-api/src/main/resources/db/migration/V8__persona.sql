-- フェーズ 4: 学習者が選べる先生（声・見た目・口調）。教える内容・採点は先生によって変えない

-- 学習者が選んだ先生（NULL は既定の先生）
ALTER TABLE app_user
    ADD COLUMN persona VARCHAR(32);

-- 返答した先生（先生の返答だけ。口調の違いを後から追えるように）
ALTER TABLE conversation_turn
    ADD COLUMN persona VARCHAR(32);
