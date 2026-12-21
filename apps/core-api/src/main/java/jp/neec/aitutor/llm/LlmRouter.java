package jp.neec.aitutor.llm;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 用途 → 階層 → プロバイダ・モデル を解決して ChatClient.Builder を返す。
 * 呼び出し側は用途だけを指定し、どのモデルかを知らない（設定だけで切り替えられる）。
 * 設定の不足・誤り（未定義の階層や未登録のプロバイダ）は起動時に失敗させる。
 */
@Component
@EnableConfigurationProperties(LlmProperties.class)
public class LlmRouter {

    private static final Logger log = LoggerFactory.getLogger(LlmRouter.class);

    private final LlmProperties properties;
    private final Map<String, LlmProvider> providers;

    public LlmRouter(LlmProperties properties, List<LlmProvider> providers) {
        this.properties = properties;
        this.providers = providers.stream().collect(Collectors.toMap(LlmProvider::id, Function.identity()));
        validate();
    }

    /** 用途に応じた ChatClient.Builder（呼ぶたびに新しいもの。defaultSystem などを足して build する） */
    public ChatClient.Builder clientBuilder(LlmPurpose purpose) {
        LlmProperties.Tier tier = tierSettings(tierFor(purpose));
        return providers.get(tier.provider()).clientBuilder(tier);
    }

    public ModelTier tierFor(LlmPurpose purpose) {
        return properties.purposes().get(purpose);
    }

    public LlmProperties.Tier tierSettings(ModelTier tier) {
        return properties.tiers().get(tier);
    }

    private void validate() {
        Map<LlmPurpose, String> resolved = new EnumMap<>(LlmPurpose.class);
        for (LlmPurpose purpose : LlmPurpose.values()) {
            ModelTier tier = properties.purposes().get(purpose);
            if (tier == null) {
                throw new IllegalStateException("tutor.llm.purposes に " + purpose + " の階層がありません");
            }
            LlmProperties.Tier settings = properties.tiers().get(tier);
            if (settings == null) {
                throw new IllegalStateException("tutor.llm.tiers に " + tier + " の設定がありません（" + purpose + " が使用）");
            }
            if (!providers.containsKey(settings.provider())) {
                throw new IllegalStateException("未登録のプロバイダです: " + settings.provider()
                        + "（登録済み: " + providers.keySet() + "）");
            }
            resolved.put(purpose, tier + " = " + settings.provider() + "/" + settings.model());
        }
        log.info("LLM routing: {}", resolved);
    }
}
