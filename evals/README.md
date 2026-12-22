# evals: プロンプトの回帰テスト

プロンプト・モデル・思考量を変えたときに、振る舞いが悪くなっていないかを確かめる。実際の LLM を呼ぶので課金される（全件で数十円程度）。

| スイート | 対象 | 判定方法 | 合格基準 |
|---|---|---|---|
| `intent-classify.yaml` | 発話分類（雑談ガード、用途 `INTENT_CLASSIFY`） | 期待ラベルと一致するか | 正解率 90% 以上、かつ LEARNING を CHITCHAT と誤判定 0 件 |
| `tutor-reply.yaml` | 先生の返答（用途 `TUTOR_CHAT`） | 判定モデル（用途 `GRADING`）が観点ごとに合否・根拠（返答の引用）・理由を付ける | 全観点を満たしたケースが 80% 以上 |
| `grading.yaml` | 採点（`Grader`、用途 `GRADING`）。**評価は正式な成績なので、採点のプロンプト・モデル・思考量を変えたら必ず実行する** | 基準ごとの到達度が期待の範囲か・根拠に期待の発言があるか・相談をフィードバックにだけ使い細部を繰り返さないか。同じケースを `repeats` 回採点し、回による到達度の揺れも数える | すべての回で期待を満たしたケースが 90% 以上 |

## 実行

```bash
cd apps/core-api && set -a && source .env && set +a
RUN_EVALS=true ./mvnw test -Dtest=EvalsTests                  # 全スイート
RUN_EVALS=true ./mvnw test -Dtest=EvalsTests#intentClassify   # 発話分類だけ（約 30 秒）
RUN_EVALS=true ./mvnw test -Dtest=EvalsTests#tutorReply       # 先生の返答だけ（約 1〜2 分）
EVAL_PERSONA=hina RUN_EVALS=true ./mvnw test -Dtest=EvalsTests#tutorReply  # 先生（口調）を指定。結果は tutor-reply@hina として先生ごとに比べる
EVAL_VOICE=true RUN_EVALS=true ./mvnw test -Dtest=EvalsTests#tutorReply    # 会話モード（短い話し言葉）の返答。EVAL_PERSONA と併用できる。結果は @voice として比べる
RUN_EVALS=true ./mvnw test -Dtest=EvalsTests#grading          # 採点だけ（12 ケース × 2 回、約 2 分）
```

モデルを変えて試すときは環境変数で上書きする（例: `AI_MODEL_LIGHT=gemini-3.1-flash-lite RUN_EVALS=true ./mvnw test -Dtest=EvalsTests#intentClassify`）。

## 結果

- `results/<スイート>-<日時>.json` に保存される（gitignore 済み）。モデル・思考量・プロンプトのハッシュ・git コミットも記録するので、何を変えた結果かを後から追える
- 実行すると、同じスイートの直前の結果と比べて合否が変わったケース（`WORSE` / `BETTER` / `NEW`）を表示する
- 残しておきたい結果（基準にする結果など）は、名前を変えてコミットする

## ケースの足し方

- `id` は結果の比較に使うので、一度決めたら変えない
- 紛らわしいケースには `note` で正解の理由を書く
- `tutor-reply` の `criteria` は「判定できる」具体的な文にする（「良い返答である」のような曖昧な観点は判定が揺れる）
- LLM の出力は揺れるので、1 回の不合格で直ちにプロンプトを変えず、2〜3 回実行して傾向を見る
- `grading` のルーブリックはケースの中で固定する（ルーブリック作成の揺れを採点の評価に混ぜない）。期待の到達度は、人が同じ基準で採点したときの値を範囲で書く。採点を誤ったと分かった実例（教員からの指摘など）は、ケースに足して再発を防ぐ
- 基準値（2026-12-21、`gemini-4-neon`）: grading 12/12、揺れ 0
