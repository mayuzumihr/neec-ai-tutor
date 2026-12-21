package jp.neec.aitutor.llm;

/** LLM を呼ぶ用途。用途 → 階層の対応は設定（tutor.llm.purposes）で決める */
public enum LlmPurpose {
    /** 先生役との対話 */
    TUTOR_CHAT,
    /** 学習者の発話の分類（雑談ガード） */
    INTENT_CLASSIFY,
    /** 回答の採点（フェーズ 3） */
    GRADING,
    /** 資料から単元構成を作る */
    UNIT_PLAN,
    /** 単元の学習目標から評価基準（ルーブリック）を作る */
    RUBRIC_DRAFT,
    /** 学習者の音声の書き起こし（音声入力） */
    TRANSCRIBE
}
