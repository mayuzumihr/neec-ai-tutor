package jp.neec.aitutor.llm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;

/** Spring コンテキストを起動せず、設定の読み取りと振り分けだけを確かめる */
class LlmRouterTests {

    /** 呼ばれた階層設定を記録する偽プロバイダ */
    static class FakeProvider implements LlmProvider {
        final String id;
        final List<LlmProperties.Tier> requested = new ArrayList<>();

        FakeProvider(String id) {
            this.id = id;
        }

        @Override
        public String id() {
            return id;
        }

        @Override
        public ChatClient.Builder clientBuilder(LlmProperties.Tier tier) {
            requested.add(tier);
            return ChatClient.builder(mock(ChatModel.class));
        }
    }

    private static Map<String, String> baseConfig() {
        Map<String, String> m = new HashMap<>();
        m.put("tutor.llm.tiers.light.provider", "google-genai");
        m.put("tutor.llm.tiers.light.model", "light-model");
        m.put("tutor.llm.tiers.light.thinking-level", "MINIMAL");
        m.put("tutor.llm.tiers.standard.provider", "google-genai");
        m.put("tutor.llm.tiers.standard.model", "standard-model");
        m.put("tutor.llm.tiers.premium.provider", "other");
        m.put("tutor.llm.tiers.premium.model", "premium-model");
        m.put("tutor.llm.purposes.tutor-chat", "standard");
        m.put("tutor.llm.purposes.intent-classify", "light");
        m.put("tutor.llm.purposes.grading", "premium");
        m.put("tutor.llm.purposes.unit-plan", "standard");
        m.put("tutor.llm.purposes.rubric-draft", "standard");
        m.put("tutor.llm.purposes.transcribe", "light");
        return m;
    }

    private static LlmProperties bind(Map<String, String> config) {
        return new Binder(new MapConfigurationPropertySource(config)).bind("tutor.llm", LlmProperties.class).get();
    }

    @Test
    void bindsKebabCaseKeysToEnums() {
        LlmProperties p = bind(baseConfig());
        assertThat(p.purposes()).containsEntry(LlmPurpose.TUTOR_CHAT, ModelTier.STANDARD)
                .containsEntry(LlmPurpose.INTENT_CLASSIFY, ModelTier.LIGHT)
                .containsEntry(LlmPurpose.GRADING, ModelTier.PREMIUM);
        assertThat(p.tiers().get(ModelTier.LIGHT).thinkingLevel()).isEqualTo("MINIMAL");
        assertThat(p.tiers().get(ModelTier.STANDARD).thinkingLevel()).isNull();
    }

    @Test
    void routesPurposeToTierAndProvider() {
        FakeProvider google = new FakeProvider("google-genai");
        FakeProvider other = new FakeProvider("other");
        LlmRouter router = new LlmRouter(bind(baseConfig()), List.of(google, other));

        router.clientBuilder(LlmPurpose.INTENT_CLASSIFY);
        router.clientBuilder(LlmPurpose.GRADING);

        assertThat(google.requested).extracting(LlmProperties.Tier::model).containsExactly("light-model");
        assertThat(other.requested).extracting(LlmProperties.Tier::model).containsExactly("premium-model");
    }

    @Test
    void purposeCanBeMovedToAnotherTierByConfigOnly() {
        Map<String, String> config = baseConfig();
        config.put("tutor.llm.purposes.tutor-chat", "premium");
        FakeProvider other = new FakeProvider("other");
        LlmRouter router = new LlmRouter(bind(config), List.of(new FakeProvider("google-genai"), other));

        router.clientBuilder(LlmPurpose.TUTOR_CHAT);

        assertThat(router.tierFor(LlmPurpose.TUTOR_CHAT)).isEqualTo(ModelTier.PREMIUM);
        assertThat(other.requested).extracting(LlmProperties.Tier::model).containsExactly("premium-model");
    }

    @Test
    void failsAtStartupWhenProviderIsUnknown() {
        assertThatThrownBy(() -> new LlmRouter(bind(baseConfig()), List.of(new FakeProvider("google-genai"))))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("未登録のプロバイダです: other");
    }

    @Test
    void failsAtStartupWhenPurposeHasNoTier() {
        Map<String, String> config = baseConfig();
        config.remove("tutor.llm.purposes.grading");
        assertThatThrownBy(() -> new LlmRouter(bind(config),
                List.of(new FakeProvider("google-genai"), new FakeProvider("other"))))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("GRADING");
    }
}
