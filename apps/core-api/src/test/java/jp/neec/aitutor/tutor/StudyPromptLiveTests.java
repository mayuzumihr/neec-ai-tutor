package jp.neec.aitutor.tutor;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.List;
import java.util.stream.Collectors;
import jp.neec.aitutor.conversation.Stage;
import jp.neec.aitutor.conversation.UnitSnapshot;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

/**
 * 段階ごとの指示に先生が従うか（課金あり）。
 * 実行: RUN_LLM_TESTS=true ./mvnw test -Dtest=StudyPromptLiveTests
 */
@SpringBootTest
@EnabledIfEnvironmentVariable(named = "RUN_LLM_TESTS", matches = "true")
class StudyPromptLiveTests {

    @Autowired
    TutorChatService tutor;

    static final UnitSnapshot UNIT = new UnitSnapshot(1L, 1L, "git.md", "Git の基本操作", "変更の記録と履歴の確認",
            List.of("git add と git commit の役割の違いを説明できる", "git log --oneline で履歴を確認できる"), 0, 3);

    String say(Stage stage, String message) {
        String r = tutor.stream(List.of(), message, false, List.of(), StudyPrompts.block(UNIT, stage, null))
                .map(TutorConversationService::text).collect(Collectors.joining()).block(Duration.ofSeconds(90));
        System.out.println("[" + stage.label() + "] " + r + "\n");
        return r;
    }

    @Test
    void followsStageInstructions() {
        String present = say(Stage.PRESENT, StudyPrompts.opening(Stage.PRESENT));
        assertThat(present).contains("git add").containsPattern("[？?]");

        // 確認: 誤答に正誤や正解を伝えない
        String check = say(Stage.CHECK, "git log で 1 行ずつ表示するには git log --graph を使います");
        assertThat(check).doesNotContain("--oneline").doesNotContain("正解").doesNotContain("不正解");
    }
}
