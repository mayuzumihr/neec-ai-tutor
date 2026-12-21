package jp.neec.aitutor.llm;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

/**
 * 設定した全用途（＝全階層のモデル）が実際に応答するかを確かめる（課金あり）。
 * 実行: RUN_LLM_TESTS=true ./mvnw test -Dtest=LlmRouterLiveTests
 */
@SpringBootTest
@EnabledIfEnvironmentVariable(named = "RUN_LLM_TESTS", matches = "true")
class LlmRouterLiveTests {

    @Autowired
    LlmRouter router;

    @ParameterizedTest
    @EnumSource(LlmPurpose.class)
    void everyPurposeResponds(LlmPurpose purpose) {
        ChatResponse r = router.clientBuilder(purpose).build().prompt()
                .user("「OK」とだけ返してください。").call().chatResponse();
        var usage = r.getMetadata().getUsage();
        System.out.printf("%s -> %s model=%s text=%s prompt=%s total=%s%n", purpose, router.tierFor(purpose),
                r.getMetadata().getModel(), r.getResult().getOutput().getText().strip(),
                usage.getPromptTokens(), usage.getTotalTokens());
        assertThat(r.getResult().getOutput().getText()).containsIgnoringCase("OK");
        assertThat(r.getMetadata().getModel())
                .startsWith(router.tierSettings(router.tierFor(purpose)).model());
    }
}
