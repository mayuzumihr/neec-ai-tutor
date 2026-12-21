package jp.neec.aitutor.tutor;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

/**
 * 実際に Vertex AI を呼ぶテスト（課金が発生するので既定では動かさない）。
 * 実行: RUN_LLM_TESTS=true ./mvnw test -Dtest=TutorChatServiceLiveTests
 */
@SpringBootTest
@EnabledIfEnvironmentVariable(named = "RUN_LLM_TESTS", matches = "true")
class TutorChatServiceLiveTests {

    @Autowired
    TutorChatService tutor;

    @Test
    void repliesInJapanese() {
        String reply = tutor.reply("こんにちは。HTTP の GET と POST の違いを一言で教えてください。");
        System.out.println("tutor> " + reply);
        assertThat(reply).isNotBlank().containsPattern("[\\p{IsHiragana}\\p{IsKatakana}]");
    }

    @Test
    void streamsInChunksWithModelAndUsage() {
        var chunks = tutor.stream(java.util.List.of(), "TCP と UDP の違いを 3 行で説明してください。", false)
                .collectList().block(java.time.Duration.ofSeconds(60));
        assertThat(chunks).isNotEmpty();
        var last = chunks.get(chunks.size() - 1).getMetadata();
        System.out.println("chunks=" + chunks.size() + " model=" + last.getModel() + " usage=" + last.getUsage());
        System.out.println("tutor> " + chunks.stream().map(TutorConversationService::text)
                .collect(java.util.stream.Collectors.joining()));
        assertThat(chunks.size()).isGreaterThan(1);
        assertThat(chunks.stream().anyMatch(c -> c.getMetadata().getModel() != null)).isTrue();
    }

    @Test
    void nudgedReplySteersBackToLearning() {
        String reply = tutor.stream(java.util.List.of(), "週末に温泉に行ってきました！とても気持ちよかったです。", true)
                .map(TutorConversationService::text).collect(java.util.stream.Collectors.joining())
                .block(java.time.Duration.ofSeconds(60));
        System.out.println("nudged tutor> " + reply);
        assertThat(reply).isNotBlank();
    }
}
