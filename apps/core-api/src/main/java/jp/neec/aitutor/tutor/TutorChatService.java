package jp.neec.aitutor.tutor;

import java.util.List;
import jp.neec.aitutor.conversation.ConversationTurn;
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

    static final String SYSTEM_PROMPT = """
            あなたは技術を独学する学習者を支える先生です。
            - 日本語で、親しみやすく簡潔に話してください。
            - 学習者が自分で考えられるよう、答えをすぐに全部言わず、ヒントや問いかけを交えてください。
            - 分からないことや確信のないことは、そうだと正直に伝えてください。
            """;

    private final ChatClient chatClient;

    public TutorChatService(LlmRouter router) {
        this.chatClient = router.clientBuilder(LlmPurpose.TUTOR_CHAT).defaultSystem(SYSTEM_PROMPT).build();
    }

    /** 履歴なしの 1 往復（動作確認用） */
    public String reply(String userMessage) {
        return chatClient.prompt().user(userMessage).call().content();
    }

    /** 直近の履歴（古い順）に続けて userMessage への返答をストリーミングする */
    public Flux<ChatResponse> stream(List<ConversationTurn> history, String userMessage) {
        List<Message> messages = history.stream()
                .filter(t -> !t.getContent().isBlank())
                .<Message>map(t -> t.getRole() == ConversationTurn.Role.USER
                        ? new UserMessage(t.getContent())
                        : new AssistantMessage(t.getContent()))
                .toList();
        return chatClient.prompt().messages(messages).user(userMessage).stream().chatResponse();
    }
}
