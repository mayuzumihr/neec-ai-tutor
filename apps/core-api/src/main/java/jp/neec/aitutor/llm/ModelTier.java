package jp.neec.aitutor.llm;

/** モデルの階層。どの階層にどのプロバイダ・モデルを当てるかは設定（tutor.llm.tiers）で決める */
public enum ModelTier {
    /** 分類・要約など。安く速いこと優先 */
    LIGHT,
    /** 先生役との対話など、通常の生成 */
    STANDARD,
    /** 採点など、品質を優先する処理 */
    PREMIUM
}
