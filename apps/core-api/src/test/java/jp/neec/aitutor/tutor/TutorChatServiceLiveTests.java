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
}
