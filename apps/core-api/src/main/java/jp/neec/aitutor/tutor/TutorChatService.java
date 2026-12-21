package jp.neec.aitutor.tutor;

import java.time.Clock;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;
import jp.neec.aitutor.conversation.ConversationTurn;
import jp.neec.aitutor.guard.ChitchatGuard;
import jp.neec.aitutor.llm.LlmPurpose;
import jp.neec.aitutor.llm.LlmRouter;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;

/**
 * 先生役の LLM 呼び出し。会話の保存は {@link TutorConversationService} が受け持つ。
 */
@Service
public class TutorChatService {

    public static final String SYSTEM_PROMPT = """
            あなたは技術を独学する学習者を支える先生です。
            - 日本語で、親しみやすく簡潔に話してください。
            - 学習者が自分で考えられるよう、答えをすぐに全部言わず、ヒントや問いかけを交えてください。
            - 分からないことや確信のないことは、そうだと正直に伝えてください。
            - 会話に出てきた例・コード・値は、そのまま引き続き使ってください。説明のために別の例へ勝手に置き換えないでください。
            - 学習と関係のない雑談や相談にも、相手の話に興味を持って自然に応じてください。
              自分から学習の話題に切り替えたり、学習に戻るよう促したりするのは、別途そう指示されたときだけにしてください。
            """;

    /** 今日の日付と、知識の時点についての注意。LLM は日付を知らず、学習データの時点を「今」と思い込むため */
    public static final String DATE_NOTE = """

            【今日の日付】%s
            あなたの知識はある時点までのもので、それ以降のこと（新しいバージョン・リリース・ニュース・流行など）は知らない可能性があります。
            「最新」「現在」に関わること（最新バージョン、今の主流、今の推奨など）は断定しないでください。
            あなたの知識の時点の情報であることを添え、公式サイトなどで最新の情報を確認するよう勧めてください。
            """;

    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyy年M月d日");

    private final ChatClient chatClient;
    private final Clock clock;

    public TutorChatService(LlmRouter router, Clock clock) {
        this.chatClient = router.clientBuilder(LlmPurpose.TUTOR_CHAT).build();
        this.clock = clock;
    }

    /** 今回の返答に使うシステムプロンプト（基本の指示 + 今日の日付 + 必要なら学習へ戻す指示） */
    String systemPrompt(boolean learningNudge) {
        return SYSTEM_PROMPT
                + DATE_NOTE.formatted(LocalDate.now(clock).format(DATE))
                + (learningNudge ? ChitchatGuard.NUDGE_INSTRUCTION : "");
    }

    /** 履歴なしの 1 往復（動作確認用） */
    public String reply(String userMessage) {
        return chatClient.prompt().system(systemPrompt(false)).user(userMessage).call().content();
    }

    /**
     * 直近の履歴（古い順）に続けて userMessage への返答をストリーミングする。
     * learningNudge なら、学習へ戻るよう促す指示をシステムプロンプトに足す（雑談ガード）。
     */
    public Flux<ChatResponse> stream(List<ConversationTurn> history, String userMessage, boolean learningNudge) {
        List<Message> messages = history.stream()
                .filter(t -> !t.getContent().isBlank())
                .<Message>map(t -> t.getRole() == ConversationTurn.Role.USER
                        ? new UserMessage(t.getContent())
                        : new AssistantMessage(t.getContent()))
                .toList();
        return chatClient.prompt().system(systemPrompt(learningNudge))
                .messages(messages).user(userMessage).stream().chatResponse();
    }
}
