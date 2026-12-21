package jp.neec.aitutor.guard;

import java.util.List;
import jp.neec.aitutor.conversation.ConversationTurn;
import jp.neec.aitutor.conversation.ConversationTurn.Intent;
import jp.neec.aitutor.llm.LlmPurpose;
import jp.neec.aitutor.llm.LlmRouter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.stereotype.Component;

/**
 * 学習者の発話を LEARNING / CONSULTATION / CHITCHAT に分類する（軽量モデル）。
 * 失敗しても会話は止めない（null を返す）。
 */
@Component
public class IntentClassifier {

    private static final Logger log = LoggerFactory.getLogger(IntentClassifier.class);

    public static final String SYSTEM_PROMPT = """
            あなたは技術学習サービスの発話分類器です。学習者の最新の発話を、次のどれか 1 つに分類してください。

            - LEARNING: 学習内容に関する質問・回答・説明の依頼・演習、先生の問いかけへの返答
            - CONSULTATION: 学習の進め方・目標・キャリア・やる気・悩みなどの相談
            - CHITCHAT: 学習と関係のない雑談（天気・趣味・食べ物・ニュースなど）、挨拶だけの発話

            判断のしかた:
            - 直前の先生の発話を文脈として考えてください。先生の質問や説明に対する短い返事（「はい」「わかりました」「もう一度お願いします」など）は LEARNING です。
            - 技術の話題でも、学習と関係のない世間話（例: 好きなゲーム機の話）は CHITCHAT です。
            - 迷ったら LEARNING にしてください（学習中の発話を雑談と誤判定するほうが害が大きいため）。
            """;

    record Result(Intent intent) {
    }

    private final ChatClient chatClient;

    public IntentClassifier(LlmRouter router) {
        this.chatClient = router.clientBuilder(LlmPurpose.INTENT_CLASSIFY).defaultSystem(SYSTEM_PROMPT).build();
    }

    /**
     * @param history     この発話より前の履歴（古い順）。直前の先生の発話だけを文脈に使う
     * @param userMessage 分類する発話
     * @return 分類結果。失敗したら null
     */
    public Intent classify(List<ConversationTurn> history, String userMessage) {
        String lastTutor = history.reversed().stream()
                .filter(t -> t.getRole() == ConversationTurn.Role.ASSISTANT)
                .map(ConversationTurn::getContent)
                .findFirst().orElse("（なし。会話の最初の発話）");
        String input = """
                直前の先生の発話:
                <tutor>
                %s
                </tutor>

                分類する学習者の発話:
                <learner>
                %s
                </learner>
                """.formatted(truncate(lastTutor, 1000), truncate(userMessage, 2000));
        try {
            Result r = chatClient.prompt().user(input).call().entity(Result.class);
            return r == null ? null : r.intent();
        } catch (RuntimeException e) {
            log.warn("intent classification failed", e);
            return null;
        }
    }

    private static String truncate(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max) + "…";
    }
}
