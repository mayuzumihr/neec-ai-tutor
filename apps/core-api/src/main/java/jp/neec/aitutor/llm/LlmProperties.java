package jp.neec.aitutor.llm;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import java.util.Map;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * tutor.llm.*: 階層ごとのモデル設定と、用途 → 階層の対応。
 *
 * @param tiers    階層 → プロバイダ・モデル
 * @param purposes 用途 → 階層
 */
@Validated
@ConfigurationProperties("tutor.llm")
public record LlmProperties(@NotEmpty Map<ModelTier, @Valid Tier> tiers,
                            @NotEmpty Map<LlmPurpose, ModelTier> purposes) {

    /**
     * @param provider      {@link LlmProvider#id()}（例: google-genai）
     * @param model         プロバイダでのモデル名
     * @param thinkingLevel 思考の量（プロバイダが解釈する。空ならプロバイダの既定）
     */
    public record Tier(@NotBlank String provider, @NotBlank String model, String thinkingLevel) {
    }
}
