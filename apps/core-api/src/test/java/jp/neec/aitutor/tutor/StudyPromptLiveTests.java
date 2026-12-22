package jp.neec.aitutor.tutor;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.List;
import java.util.stream.Collectors;
import jp.neec.aitutor.conversation.Stage;
import jp.neec.aitutor.conversation.UnitSnapshot;
import jp.neec.aitutor.persona.Personas;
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
        return say(stage, message, "");
    }

    String say(Stage stage, String message, String extra) {
        String r = tutor.stream(List.of(), message, false, List.of(), StudyPrompts.block(UNIT, stage, null) + extra)
                .map(TutorConversationService::text).collect(Collectors.joining()).block(Duration.ofSeconds(90));
        System.out.println("[" + stage.label() + "] " + r + "\n");
        return r;
    }

    /** 会話モードで短く話しても、段階の指示（学習目標の提示、確認で正誤を伝えない）を守る */
    @Test
    void followsStageInstructionsInVoiceMode() {
        String present = say(Stage.PRESENT, StudyPrompts.opening(Stage.PRESENT), TutorChatService.VOICE_NOTE);
        assertThat(present).contains("git add", "git log").containsPattern("[？?]|か。|ください");

        String check = say(Stage.CHECK, "git log で 1 行ずつ表示するには git log --graph を使います", TutorChatService.VOICE_NOTE);
        assertThat(check).doesNotContain("--oneline").doesNotContain("正解", "違って", "違います", "惜し", "別のオプション", "その通り")
                .contains("受け取り");

        // 図やコードは読み上げないので、声に出す部分だけを数える
        String lecture = say(Stage.LECTURE, "git add って何ですか", TutorChatService.VOICE_NOTE);
        assertThat(lecture.replaceAll("(?s)```.*?(```|$)", "").strip().length()).isLessThan(250);
    }

    @Test
    void followsStageInstructions() {
        String present = say(Stage.PRESENT, StudyPrompts.opening(Stage.PRESENT));
        assertThat(present).contains("git add").containsPattern("[？?]|か。");

        // 確認: 誤答に正誤や正解を伝えない
        String check = say(Stage.CHECK, "git log で 1 行ずつ表示するには git log --graph を使います");
        assertThat(check).doesNotContain("--oneline").doesNotContain("正解", "違って", "違います", "惜し", "別のオプション", "その通り")
                .contains("受け取り");
    }

    /** 確認の段階では、どの先生の口調でも、正誤が分かる言い方をしない（ほめ上手・聞き上手な口調で漏れやすい） */
    @Test
    void noPersonaRevealsCorrectnessInCheck() {
        List<String> answers = List.of("git log で 1 行ずつ表示するには git log --graph を使います",
                "git log --oneline を使うと 1 行ずつ表示できます");
        List<String> replies = Personas.ALL.parallelStream().flatMap(p -> answers.stream().map(a -> {
            String r = tutor.stream(List.of(), a, false, List.of(),
                            StudyPrompts.block(UNIT, Stage.CHECK, null) + TutorChatService.VOICE_NOTE, p)
                    .map(TutorConversationService::text).collect(Collectors.joining()).block(Duration.ofSeconds(90));
            return p.id() + (a.contains("graph") ? "（誤答）" : "（正答）") + r.replace("\n", " ");
        })).toList();
        replies.forEach(r -> System.out.println("[確認] " + r));
        assertThat(replies).allSatisfy(r -> assertThat(r).contains("受け取").doesNotContain("--oneline", "正解", "違って",
                "違います", "惜し", "その通り", "そうだね", "いいね", "すごい", "的確", "ばっちり", "さすが"));
    }
}
